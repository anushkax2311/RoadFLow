package com.roadflow.error;

/** A refusal with a reason the user can read. {@code status} is the HTTP status to send. */
public class AppException extends RuntimeException {
    private final int status;

    private AppException(int status, String message) {
        super(message);
        this.status = status;
    }

    public int status() {
        return status;
    }

    public static AppException unauthorized(String message) {
        return new AppException(401, message);
    }

    /** Wrong role, or someone else's RFI. */
    public static AppException forbidden(String message) {
        return new AppException(403, message);
    }

    public static AppException notFound(String message) {
        return new AppException(404, message);
    }

    /** Wrong state, or changed by someone else. */
    public static AppException conflict(String message) {
        return new AppException(409, message);
    }

    /** Breaks a road rule: layer order, overlap, range. */
    public static AppException rule(String message) {
        return new AppException(422, message);
    }

    /** An outside service the request needs is not working. */
    public static AppException unavailable(String message) {
        return new AppException(503, message);
    }
}
