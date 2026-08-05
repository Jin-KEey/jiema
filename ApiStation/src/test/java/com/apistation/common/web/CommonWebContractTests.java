package com.apistation.common.web;

import com.apistation.common.api.error.BusinessException;
import com.apistation.common.api.error.CommonErrorCode;
import com.apistation.common.api.response.ApiResponse;
import com.apistation.common.internal.web.GlobalExceptionHandler;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(controllers = CommonWebContractTests.TestController.class)
@AutoConfigureMockMvc(addFilters = false)
@Import({GlobalExceptionHandler.class, CommonWebContractTests.TestController.class})
@ActiveProfiles("test")
class CommonWebContractTests {

    private final MockMvc mockMvc;

    @Autowired
    CommonWebContractTests(MockMvc mockMvc) {
        this.mockMvc = mockMvc;
    }

    @Test
    void successResponseUsesTheUnifiedContract() throws Exception {
        mockMvc.perform(get("/test/common/success"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.code").value("COMMON_SUCCESS"))
                .andExpect(jsonPath("$.message").value("成功"))
                .andExpect(jsonPath("$.data.value").value("ok"))
                .andExpect(jsonPath("$.errors").isEmpty())
                .andExpect(jsonPath("$.timestamp").isString());
    }

    @Test
    void invalidRequestBodyReturnsFieldErrors() throws Exception {
        mockMvc.perform(post("/test/common/validation")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.success").value(false))
                .andExpect(jsonPath("$.code").value("COMMON_VALIDATION_FAILED"))
                .andExpect(jsonPath("$.message").value("请求参数校验失败"))
                .andExpect(jsonPath("$.errors[0].field").value("name"))
                .andExpect(jsonPath("$.errors[0].message").value("名称不能为空"));
    }

    @Test
    void malformedJsonDoesNotExposeParserDetails() throws Exception {
        mockMvc.perform(post("/test/common/validation")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("COMMON_INVALID_REQUEST"))
                .andExpect(jsonPath("$.errors[0].field").value("body"))
                .andExpect(jsonPath("$.errors[0].message").value("请求体格式不正确"));
    }

    @Test
    void invalidRequestParameterReturnsValidationErrors() throws Exception {
        mockMvc.perform(get("/test/common/parameter").param("count", "0"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("COMMON_VALIDATION_FAILED"))
                .andExpect(jsonPath("$.errors[0].field").value("count"))
                .andExpect(jsonPath("$.errors[0].message").value("数量必须大于等于 1"));
    }

    @Test
    void typeMismatchReturnsAStableParameterError() throws Exception {
        mockMvc.perform(get("/test/common/parameter").param("count", "not-a-number"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("COMMON_INVALID_REQUEST"))
                .andExpect(jsonPath("$.errors[0].field").value("count"))
                .andExpect(jsonPath("$.errors[0].message").value("参数类型不正确"));
    }

    @Test
    void missingParameterReturnsAStableParameterError() throws Exception {
        mockMvc.perform(get("/test/common/parameter"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("COMMON_INVALID_REQUEST"))
                .andExpect(jsonPath("$.errors[0].field").value("count"))
                .andExpect(jsonPath("$.errors[0].message").value("缺少必填参数"));
    }

    @Test
    void businessExceptionUsesItsStableCodeAndStatus() throws Exception {
        mockMvc.perform(get("/test/common/business-error"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.success").value(false))
                .andExpect(jsonPath("$.code").value("COMMON_CONFLICT"))
                .andExpect(jsonPath("$.message").value("资源状态已经发生变化"))
                .andExpect(jsonPath("$.errors").isEmpty());
    }

    @Test
    void unexpectedExceptionDoesNotExposeInternalDetails() throws Exception {
        mockMvc.perform(get("/test/common/unexpected-error"))
                .andExpect(status().isInternalServerError())
                .andExpect(jsonPath("$.success").value(false))
                .andExpect(jsonPath("$.code").value("COMMON_INTERNAL_ERROR"))
                .andExpect(jsonPath("$.message").value("系统内部错误"))
                .andExpect(content().string(not(containsString("sensitive implementation detail"))));
    }

    @Test
    void missingResourceUsesTheUnifiedNotFoundResponse() throws Exception {
        mockMvc.perform(get("/test/common/not-found"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("COMMON_RESOURCE_NOT_FOUND"));
    }

    @Test
    void unsupportedMethodUsesTheUnifiedResponse() throws Exception {
        mockMvc.perform(post("/test/common/success"))
                .andExpect(status().isMethodNotAllowed())
                .andExpect(jsonPath("$.code").value("COMMON_METHOD_NOT_ALLOWED"));
    }

    @Test
    void unsupportedMediaTypeUsesTheUnifiedResponse() throws Exception {
        mockMvc.perform(post("/test/common/validation")
                        .contentType(MediaType.TEXT_PLAIN)
                        .content("name=test"))
                .andExpect(status().isUnsupportedMediaType())
                .andExpect(jsonPath("$.code").value("COMMON_UNSUPPORTED_MEDIA_TYPE"));
    }

    @RestController
    @RequestMapping("/test/common")
    public static class TestController {

        @GetMapping("/success")
        ApiResponse<Map<String, String>> success() {
            return ApiResponse.success(Map.of("value", "ok"));
        }

        @PostMapping("/validation")
        ApiResponse<TestRequest> validateBody(@Valid @RequestBody TestRequest request) {
            return ApiResponse.success(request);
        }

        @GetMapping("/parameter")
        ApiResponse<Integer> validateParameter(
                @RequestParam @Min(value = 1, message = "数量必须大于等于 1") int count) {
            return ApiResponse.success(count);
        }

        @GetMapping("/business-error")
        ApiResponse<Void> businessError() {
            throw new BusinessException(CommonErrorCode.CONFLICT, "资源状态已经发生变化");
        }

        @GetMapping("/unexpected-error")
        ApiResponse<Void> unexpectedError() {
            throw new IllegalStateException("sensitive implementation detail");
        }
    }

    record TestRequest(@NotBlank(message = "名称不能为空") String name) {
    }
}
