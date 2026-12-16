package com.medistock;

import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.server.ResponseStatusException;

import java.util.LinkedHashMap;
import java.util.Map;

@RestControllerAdvice
class GlobalExceptionHandler {
 @ExceptionHandler(ResponseStatusException.class)
 ResponseEntity<Map<String,Object>> handle(ResponseStatusException ex) {
  String reason = ex.getReason();
  Map<String,Object> body = new LinkedHashMap<>();
  body.put("message", reason == null || reason.isBlank() ? "Request failed" : reason);
  body.put("status", ex.getStatusCode().value());
  return ResponseEntity.status(ex.getStatusCode()).body(body);
 }
}
