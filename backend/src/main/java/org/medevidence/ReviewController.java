package org.medevidence;

import java.util.List;
import java.util.UUID;
import org.springframework.http.*;
import org.springframework.web.bind.annotation.*;

@RestController
@CrossOrigin(origins = "${app.frontend-origin}")
@RequestMapping("/api")
final class ReviewController {
    record ReviewRequest(String question, List<String> pmids) {}
    record Capabilities(boolean semantic, boolean review) {}
    private final ReviewTasks tasks;
    private final ReviewStore store;
    private final ModelClient model;
    @org.springframework.beans.factory.annotation.Value("${app.local-only:true}")
    private boolean localOnly = true;

    ReviewController(ReviewTasks tasks, ReviewStore store, ModelClient model) {
        this.tasks = tasks;
        this.store = store;
        this.model = model;
    }

    @GetMapping("/capabilities")
    ApiResponse capabilities() {
        return new ApiResponse("OK", "功能配置", new Capabilities(model.available(), model.available() && store.configured()));
    }

    record ModelSettings(boolean modelConfigured, List<String> missingModelSettings, ReviewStore.DatabaseStatus database) {}

    @GetMapping("/models/status")
    ResponseEntity<ApiResponse> modelStatus(jakarta.servlet.http.HttpServletRequest http) {
        requireLocal(http);
        var status = new ModelSettings(model.available(), model.missingSettings(), store.inspectConnection());
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
            .body(new ApiResponse("OK", "模型配置状态", status));
    }

    @PostMapping("/models/connection-test")
    ApiResponse testModel(jakarta.servlet.http.HttpServletRequest http) {
        requireLocal(http);
        model.verifyConnection();
        return new ApiResponse("OK", "模型连接和 JSON 响应验证成功。", null);
    }

    @PostMapping("/reviews")
    ResponseEntity<ApiResponse> submit(@RequestBody ReviewRequest request, jakarta.servlet.http.HttpServletRequest http) {
        requireLocal(http);
        var task = tasks.submit(request.question(), request.pmids());
        return ResponseEntity.status(task.state().equals("SUCCESS") ? HttpStatus.OK : HttpStatus.ACCEPTED)
            .body(new ApiResponse("OK", "综述任务已受理。", task));
    }

    @GetMapping("/reviews/{id}")
    ApiResponse get(@PathVariable UUID id, jakarta.servlet.http.HttpServletRequest http) {
        requireLocal(http);
        return new ApiResponse("OK", "综述任务状态", store.get(id.toString()));
    }
    private void requireLocal(jakarta.servlet.http.HttpServletRequest request) {
        if (!localOnly) return;
        try {
            if (java.net.InetAddress.getByName(request.getRemoteAddr()).isLoopbackAddress()) return;
        } catch (java.net.UnknownHostException ignored) {
            // Deny requests whose address cannot be interpreted.
        }
        throw new SearchProblem(HttpStatus.FORBIDDEN, "LOCAL_REVIEW_ONLY", "此功能仅支持本机单用户模式。");
    }
}
