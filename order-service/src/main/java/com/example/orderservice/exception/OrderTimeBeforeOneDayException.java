package com.example.orderservice.exception;

public class OrderTimeBeforeOneDayException extends RuntimeException {
    public OrderTimeBeforeOneDayException(String message) {
        super(message);
    }
    
}
