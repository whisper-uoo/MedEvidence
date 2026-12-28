package org.medevidence;

import org.springframework.http.*;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.HttpMediaTypeNotSupportedException;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.servlet.resource.NoResourceFoundException;

@RestControllerAdvice
final class ApiErrors {
    @ExceptionHandler(SearchProblem.class)
    ResponseEntity<ApiResponse> searchError(SearchProblem problem) {
        var response = ResponseEntity.status(problem.status);
        if (problem.retryAfter != null) response.header("Retry-After", problem.retryAfter);
        return response.body(new ApiResponse(problem.code, problem.getMessage(), null));
    }

    @ExceptionHandler({HttpMessageNotReadableException.class, MethodArgumentTypeMismatchException.class})
    ResponseEntity<ApiResponse> invalidBody() {
        return ResponseEntity.badRequest().body(new ApiResponse("INVALID_REQUEST", "请求参数或 JSON 格式不正确。", null));
    }

    @ExceptionHandler(HttpRequestMethodNotSupportedException.class)
    ResponseEntity<ApiResponse> methodNotAllowed() {
        return ResponseEntity.status(HttpStatus.METHOD_NOT_ALLOWED)
            .body(new ApiResponse("METHOD_NOT_ALLOWED", "该接口不支持此请求方法。", null));
    }

    @ExceptionHandler(HttpMediaTypeNotSupportedException.class)
    ResponseEntity<ApiResponse> unsupportedMediaType() {
        return ResponseEntity.status(HttpStatus.UNSUPPORTED_MEDIA_TYPE)
            .body(new ApiResponse("UNSUPPORTED_MEDIA_TYPE", "请求体须使用 application/json。", null));
    }

    @ExceptionHandler(NoResourceFoundException.class)
    ResponseEntity<ApiResponse> notFound() {
        return ResponseEntity.status(HttpStatus.NOT_FOUND)
            .body(new ApiResponse("NOT_FOUND", "请求的接口或资源不存在。", null));
    }
}
