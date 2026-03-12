package com.awsmonitor.exception;

public class AwsClientException extends RuntimeException {
    public AwsClientException(String message) { super(message); }
    public AwsClientException(String message, Throwable cause) { super(message, cause); }
}
