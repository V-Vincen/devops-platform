package com.vincent.devops.releaseexecution;

import com.vincent.devops.auth.security.DevopsUserPrincipal;
import com.vincent.devops.auth.security.ProjectAccessService;
import com.vincent.devops.releaseexecution.event.PromotionCreated;
import com.vincent.devops.releaseexecution.event.PromotionReady;
import org.junit.jupiter.api.Test;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.Authentication;
import tools.jackson.databind.json.JsonMapper;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.*;

class ReleaseReviewTest {
    private final JdbcTemplate db = mock(JdbcTemplate.class);
    private final ApplicationEventPublisher events = mock(ApplicationEventPublisher.class);
    private final ProjectAccessService access = mock(ProjectAccessService.class);
    private final ReleaseReview review = new ReleaseReview(db, new JsonMapper(), events, mock(ReleaseJournal.class), access);
    private final PromotionCreated request = new PromotionCreated(1L, 2L, 3L, Map.of("IMAGE_TAG", "v1"));

    @Test
    void waitingDoesNotDispatch() {
        when(db.queryForMap(anyString(), eq(3L))).thenReturn(Map.of("approval_required", true));
        review.submitted(request);
        verifyNoInteractions(events);
    }

    @Test
    void exemptDispatchesOriginalParameters() {
        when(db.queryForMap(anyString(), eq(3L))).thenReturn(Map.of("approval_required", false));
        review.submitted(request);
        verify(events).publishEvent(new PromotionReady(1L, 2L, 3L, request.parameters()));
    }

    @Test
    void evenAdminCannotApproveOwnRequest() {
        Authentication auth = mock(Authentication.class);
        when(auth.getPrincipal()).thenReturn(new DevopsUserPrincipal(4L, "admin", "管理员", "ADMIN"));
        when(access.isAdmin(auth)).thenReturn(true);
        when(db.queryForList(anyString(), eq(3L), eq(1L))).thenReturn(List.of(Map.of(
                "service_id", 2L, "environment_id", 5L, "requested_by", "admin")));
        assertThrows(AccessDeniedException.class, () -> review.decide(auth, 1L, 3L, true, ""));
        verifyNoInteractions(events);
    }
}
