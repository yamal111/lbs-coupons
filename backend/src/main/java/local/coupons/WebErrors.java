package local.coupons;

import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.*;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;

@RestControllerAdvice
public class WebErrors {
    private static final Logger log = LoggerFactory.getLogger(WebErrors.class);

    private ResponseEntity<?> error(int status, String message) {
        return ResponseEntity.status(status).body(Map.of("message", message));
    }

    @ExceptionHandler(ApiError.class)
    ResponseEntity<?> domain(ApiError ex) { return error(ex.status, ex.getMessage()); }

    @ExceptionHandler({HttpMessageNotReadableException.class, MissingServletRequestParameterException.class,
        MethodArgumentTypeMismatchException.class})
    ResponseEntity<?> malformed(Exception ex) { return error(400, "请检查请求字段及格式"); }

    @ExceptionHandler({TransientDataAccessException.class, DataAccessResourceFailureException.class})
    ResponseEntity<?> busy(Exception ex) {
        log.warn("Database temporarily unavailable ({})", ex.getClass().getSimpleName());
        return error(503, "系统繁忙，请稍后重试");
    }

    @ExceptionHandler(DataIntegrityViolationException.class)
    ResponseEntity<?> conflict(DataIntegrityViolationException ex) {
        return error(409, "数据与已有记录冲突，请刷新后重试");
    }
}
