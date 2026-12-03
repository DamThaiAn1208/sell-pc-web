package iuh.fit.webpc.controller;

import iuh.fit.webpc.exception.*;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.*;
import org.springframework.dao.*;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.multipart.MaxUploadSizeExceededException;
import org.springframework.web.servlet.ModelAndView;

@ControllerAdvice
public class ApplicationExceptionAdvice {
    private static final Logger log = LoggerFactory.getLogger(ApplicationExceptionAdvice.class);

    @ExceptionHandler(AccessDeniedException.class)
    public ModelAndView denied() {
        return error(403, "Bạn không có quyền truy cập nội dung này.");
    }

    @ExceptionHandler({NotFoundException.class, org.springframework.web.servlet.resource.NoResourceFoundException.class, org.springframework.web.servlet.NoHandlerFoundException.class})
    public ModelAndView missing() {
        return error(404, "Không tìm thấy trang hoặc dữ liệu yêu cầu.");
    }

    @ExceptionHandler(org.springframework.web.HttpRequestMethodNotSupportedException.class)
    public ModelAndView method() {
        return error(405, "Thao tác không được hỗ trợ tại địa chỉ này.");
    }

    @ExceptionHandler({BusinessException.class, MethodArgumentTypeMismatchException.class, MaxUploadSizeExceededException.class, org.springframework.web.bind.MissingServletRequestParameterException.class})
    public ModelAndView invalid(Exception e) {
        return error(400, e instanceof BusinessException ? e.getMessage() : "Dữ liệu không hợp lệ hoặc ảnh vượt quá 5 MB. Vui lòng quay lại và kiểm tra.");
    }

    @ExceptionHandler({OptimisticLockingFailureException.class, PessimisticLockingFailureException.class, DataIntegrityViolationException.class})
    public ModelAndView conflict(Exception e) {
        log.warn("Concurrent data change: {}", e.getClass().getSimpleName());
        return error(409, "Dữ liệu vừa thay đổi. Vui lòng tải lại trang và thử lại.");
    }

    @ExceptionHandler(Exception.class)
    public ModelAndView unexpected(Exception e) {
        log.error("Request failed", e);
        return error(500, "Không thể xử lý yêu cầu lúc này. Vui lòng thử lại sau.");
    }

    private ModelAndView error(int status, String message) {
        ModelAndView v = new ModelAndView(status == 403 ? "error/403" : status == 404 ? "error/404" : "error");
        v.setStatus(HttpStatus.valueOf(status));
        v.addObject("status", status);
        v.addObject("error", message);
        v.addObject("message", message);
        v.addObject("errorMessage", message);
        return v;
    }
}
