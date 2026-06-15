package com.lamprino.marketdata.provider.common;

public class DataProviderUnavailableException extends RuntimeException {

    public DataProviderUnavailableException(String message) {
        super(message);
    }

    public DataProviderUnavailableException(String message, Throwable cause) {
        super(message, cause);
    }
}
