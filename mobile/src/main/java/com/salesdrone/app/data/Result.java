package com.salesdrone.app.data;

public interface Result<T> {
    void success(T value);
    void failure(ApiError error);
}
