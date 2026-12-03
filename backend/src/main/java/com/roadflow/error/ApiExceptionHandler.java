package com.roadflow.error;

import com.roadflow.db.DbException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;

/** Every refusal reaches the client as {"message": "..."}. */
@RestControllerAdvice
public class ApiExceptionHandler {

    record ErrorBody(String message) {}

    @ExceptionHandler(AppException.class)
    ResponseEntity<ErrorBody> refused(AppException e) {
        return ResponseEntity.status(e.status()).body(new ErrorBody(e.getMessage()));
    }

    /** Last line of defence: the database refused a clashing write. */
    @ExceptionHandler(DbException.class)
    ResponseEntity<ErrorBody> database(DbException e) {
        if ("23P01".equals(e.sqlState()) || "23505".equals(e.sqlState())) {
            return ResponseEntity.status(HttpStatus.CONFLICT)
                    .body(new ErrorBody("Someone else changed this just now. Reload and try again."));
        }
        throw e;
    }

    @ExceptionHandler(MethodArgumentNotValidException.class)
    ResponseEntity<ErrorBody> invalid(MethodArgumentNotValidException e) {
        String fields = String.join(", ", e.getBindingResult().getFieldErrors().stream()
                .map(f -> f.getField() + " " + f.getDefaultMessage())
                .toList());
        return ResponseEntity.badRequest().body(new ErrorBody(fields));
    }

    @ExceptionHandler({HttpMessageNotReadableException.class,
            MethodArgumentTypeMismatchException.class,
            MissingServletRequestParameterException.class})
    ResponseEntity<ErrorBody> unreadable(Exception e) {
        return ResponseEntity.badRequest().body(new ErrorBody("The request could not be read"));
    }
}
