package com.vincent.devops.integration.jenkins;

import com.vincent.devops.releaseexecution.dto.PipelineRunResponse;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class JenkinsMonitorTest {
    private final JenkinsHttpClient client = mock(JenkinsHttpClient.class);
    private final PipelineRunResponse run = mock(PipelineRunResponse.class);
    private final JenkinsMonitor monitor = new JenkinsMonitor(client, new JsonMapper(),
            new JenkinsIntegrationProperties(true, "http://localhost", "", "", "folder/build", "", ""));
    private static final String IDENTITY = "\"actions\":[{\"parameters\":[{\"name\":\"PIPELINE_RUN_ID\",\"value\":\"100\"}]}]";

    @Test
    void resolvesQueueAndStopsOnlyMatchingBuild() {
        when(run.id()).thenReturn("100");
        when(run.jenkinsJobName()).thenReturn("folder/build");
        when(run.jenkinsBuildUrl()).thenReturn("https://other.invalid/queue/item/24/");
        when(client.operation(startsWith("queue/item/24/"), eq(false)))
                .thenReturn("{" + IDENTITY + ",\"executable\":{\"number\":9}}");
        when(client.operation(startsWith("job/folder/job/build/9/api/"), eq(false)))
                .thenReturn("{" + IDENTITY + ",\"result\":null}");
        var state = monitor.inspect(run);
        assertEquals("RUNNING", state.status());
        monitor.cancel(state);
        verify(client).operation("job/folder/job/build/9/stop", true);
    }

    @Test
    void rejectsUnrelatedQueueItem() {
        when(run.id()).thenReturn("101");
        when(run.jenkinsJobName()).thenReturn("folder/build");
        when(run.jenkinsBuildUrl()).thenReturn("/queue/item/42/");
        when(client.operation(anyString(), eq(false))).thenReturn("{" + IDENTITY + "}");
        assertThrows(IllegalArgumentException.class, () -> monitor.inspect(run));
        verify(client, never()).operation(anyString(), eq(true));
    }

    @Test
    void redactsCommonCredentials() {
        String log = JenkinsMonitor.redact("start\nTOKEN=test1\nhttps://user:test2@host\n-----BEGIN PRIVATE KEY-----\ntest3\n-----END PRIVATE KEY-----\nend");
        assertFalse(log.contains("test"));
        assertTrue(log.contains("end"));
    }
}
