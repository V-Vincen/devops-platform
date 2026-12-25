package com.vincent.devops.runtime;

import io.fabric8.kubernetes.api.model.PodBuilder;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.security.access.AccessDeniedException;

import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class RuntimeTest {
    private RuntimeController controller(String mode) {
        JdbcTemplate db = mock(JdbcTemplate.class);
        when(db.query(anyString(), org.mockito.ArgumentMatchers.<RowMapper<RuntimeController.Target>>any(),
                eq(2L), eq(1L))).thenReturn(List.of(new RuntimeController.Target("lab", "test")));
        return new RuntimeController(db, Optional.empty(), mode);
    }

    @Test
    void disabledNeverReturnsDemoOrLogs() {
        var controller = controller("disabled");
        assertEquals("disabled", controller.snapshot(1L, 2L).data().mode());
        assertThrows(AccessDeniedException.class, () -> controller.logs(1L, 2L, "pod", "app", 500, false));
    }

    @Test
    void validatesTargetAndLimits() {
        var controller = controller("mock");
        assertThrows(com.vincent.devops.common.ResourceNotFoundException.class, () -> controller.snapshot(3L, 2L));
        assertThrows(IllegalArgumentException.class, () -> controller.logs(1L, 2L, "../pod", "app", 50, false));
        assertThrows(IllegalArgumentException.class, () -> controller.logs(1L, 2L, "pod", "app", 2001, false));
    }

    @Test
    void masksWholeLinesBeforeReturning() {
        var result = controller("mock").logs(1L, 2L, "order-75bc1", "application", 2, true).data();
        assertEquals(2, result.lines().count());
        assertFalse(result.contains("demo"));
        assertEquals("ok\n[敏感内容已隐藏]", RuntimeController.mask("ok\nAuthorization: Bearer abc xyz"));
    }

    @Test
    void readsWaitingReasonAndRestartCount() {
        var pod = new PodBuilder().withNewMetadata().withName("order").endMetadata()
                .withNewSpec().addNewContainer().withName("web").endContainer().endSpec()
                .withNewStatus().withPhase("Running").addNewContainerStatus().withRestartCount(3)
                .withNewState().withNewWaiting().withReason("CrashLoopBackOff").endWaiting().endState()
                .endContainerStatus().endStatus().build();
        var instance = ClusterReader.pod(pod);
        assertEquals("CrashLoopBackOff", instance.phase());
        assertEquals(3, instance.restarts());
        assertFalse(instance.ready());
        assertEquals(List.of("web"), instance.containers());
    }
}
