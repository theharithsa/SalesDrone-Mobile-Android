package com.salesdrone.app.data;

public final class ApiError extends Exception {
    public final int status;
    public final String code;

    public ApiError(int status, String code, String message) {
        super(message);
        this.status = status;
        this.code = code;
    }
}
