package com.vincent.devops.integration.jenkins;

import com.vincent.devops.releaseexecution.dto.PipelineRunResponse;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.net.URI;
import java.util.regex.Pattern;

/** 仅访问配置的 Jenkins。队列地址只提取数字，不直接跟随数据库里的 URL。 */
@Component
@ConditionalOnProperty(name = "devops.integration.jenkins.enabled", havingValue = "true")
public class JenkinsMonitor {
    public record State(String status, Long number, String queue, String stage) {}
    private final JenkinsHttpClient client;
    private final JsonMapper json;
    private final String job;
    private final String path;

    public JenkinsMonitor(JenkinsHttpClient client, JsonMapper json, JenkinsIntegrationProperties properties) {
        this.client = client;
        this.json = json;
        this.job = properties.jobName();
        if (job == null || !job.matches("[A-Za-z0-9_. -]+(?:/[A-Za-z0-9_. -]+)*")
                || job.contains("..")) throw new IllegalArgumentException("Jenkins 任务名不合法");
        this.path = "job/" + job.replace("/", "/job/").replace(" ", "%20") + "/";
    }

    private JsonNode read(String endpoint) {
        return json.readTree(client.operation(endpoint, false));
    }

    private void verify(JsonNode item, PipelineRunResponse run) {
        for (var action : item.path("actions")) {
            for (var parameter : action.path("parameters")) {
                if ("PIPELINE_RUN_ID".equals(parameter.path("name").asString())
                        && run.id().equals(parameter.path("value").asString())) return;
            }
        }
        throw new IllegalArgumentException("Jenkins 任务标识与平台记录不匹配");
    }

    public State inspect(PipelineRunResponse run) {
        if (!job.equals(run.jenkinsJobName())) throw new IllegalArgumentException("当前任务未关联此 Jenkins Job");
        Long number = run.jenkinsBuildNumber();
        if (number == null || number <= 0) {
            if (run.jenkinsBuildUrl() == null) throw new IllegalArgumentException("缺少 Jenkins 队列地址");
            var match = Pattern.compile("/queue/item/([0-9]+)/?$").matcher(URI.create(run.jenkinsBuildUrl()).getPath());
            if (!match.find()) throw new IllegalArgumentException("无可用的 Jenkins 队列编号");
            var id = match.group(1);
            var item = read("queue/item/" + id + "/api/json?tree=cancelled,executable%5Bnumber%5D,actions%5Bparameters%5Bname,value%5D%5D");
            verify(item, run);
            if (item.path("cancelled").asBoolean(false)) return new State("CANCELED", null, id, "排队已取消");
            number = item.path("executable").path("number").asLong(0);
            if (number <= 0) return new State("PENDING", null, id, "等待执行节点");
        }
        var build = read(path + number + "/api/json?tree=building,result,actions%5Bparameters%5Bname,value%5D%5D");
        verify(build, run);
        String result = build.path("result").asString("");
        String status = switch (result) {
            case "SUCCESS" -> "SUCCESS";
            case "ABORTED", "NOT_BUILT" -> "CANCELED";
            case "FAILURE", "UNSTABLE" -> "FAILED";
            case "" -> "RUNNING";
            default -> throw new IllegalArgumentException("Jenkins 构建状态未知");
        };
        return new State(status, number, null, result.isEmpty() ? "运行中" : result);
    }

    public void cancel(State state) {
        if ("PENDING".equals(state.status())) client.operation("queue/cancelItem?id=" + state.queue(), true);
        else if ("RUNNING".equals(state.status())) client.operation(path + state.number() + "/stop", true);
        else throw new IllegalArgumentException("任务已结束，请核对状态");
    }

    public String log(State state) {
        if (state.number() == null) return "尚无控制台输出";
        return redact(client.operation(path + state.number() + "/consoleText", false));
    }

    static String redact(String text) {
        return text.replaceAll("(?s)-----BEGIN [^-]*PRIVATE KEY-----.*?(?:-----END [^-]*PRIVATE KEY-----|$)", "[私钥已隐藏]")
                .replaceAll("(?im)^.*(?:authorization|password|passwd|secret|token|api[_-]?key|credential|private key).*$", "[敏感行已隐藏]")
                .replaceAll("(?i)(https?://)[^\\s/]+@", "$1***@");
    }

    public String stages(State state) {
        if (state.number() == null) return state.stage();
        try {
            var names = new java.util.ArrayList<String>();
            for (var stage : read(path + state.number() + "/wfapi/describe").path("stages")) {
                names.add(stage.path("name").asString() + " · " + stage.path("status").asString());
            }
            if (!names.isEmpty()) return redact(String.join(" → ", names));
        } catch (RuntimeException ignored) {
            // 未安装 Pipeline REST API 时仍可显示总体状态。
        }
        return state.stage();
    }
}
