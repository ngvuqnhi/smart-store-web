package vn.nhom05.smartstore.common;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.ConstraintViolationException;
import java.util.Map;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.server.ResponseStatusException;

/** Lỗi của mọi API JSON (@RestController) trả về cùng một dạng; trang HTML dùng trang lỗi mặc định. */
@RestControllerAdvice(annotations = RestController.class)
public class ApiErrors {
    @ExceptionHandler(ResponseStatusException.class)
    ResponseEntity<?> status(ResponseStatusException ex, HttpServletRequest req) {
        return ResponseEntity.status(ex.getStatusCode())
                .body(Map.of(
                        "status",
                        ex.getStatusCode().value(),
                        "message",
                        ex.getReason() == null ? "Yêu cầu không hợp lệ." : ex.getReason(),
                        "path",
                        req.getRequestURI()));
    }

    @ExceptionHandler({
        MethodArgumentNotValidException.class,
        HttpMessageNotReadableException.class,
        MethodArgumentTypeMismatchException.class,
        ConstraintViolationException.class
    })
    ResponseEntity<?> validation(Exception ex) {
        return ResponseEntity.badRequest()
                .body(Map.of(
                        "status",
                        400,
                        "message",
                        "Dữ liệu không hợp lệ. Kiểm tra kiểu, độ dài và các trường bắt buộc."));
    }

    @ExceptionHandler(DataIntegrityViolationException.class)
    ResponseEntity<?> conflict(DataIntegrityViolationException ex) {
        return ResponseEntity.status(409)
                .body(Map.of("status", 409, "message", "Dữ liệu trùng hoặc không đáp ứng ràng buộc."));
    }
}
