package com.szh.monitor.controller;

import com.szh.monitor.entity.PushRecipient;
import com.szh.monitor.service.impl.PushRecipientDirectory;
import lombok.Data;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Collections;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/push-recipients")
public class PushRecipientController {
    private final PushRecipientDirectory directory;

    public PushRecipientController(PushRecipientDirectory directory) {
        this.directory = directory;
    }

    @GetMapping
    public List<PushRecipient> list() {
        return directory.list();
    }

    @PostMapping
    public ResponseEntity<PushRecipient> create(@RequestBody EditRecipient request) {
        return ResponseEntity.status(HttpStatus.CREATED).body(directory.create(request.getName(), request.getMobile()));
    }

    @PutMapping("/{id}")
    public ResponseEntity<PushRecipient> update(@PathVariable long id, @RequestBody EditRecipient request) {
        PushRecipient updated = directory.update(id, request.getName(), request.getMobile());
        return updated == null ? ResponseEntity.notFound().build() : ResponseEntity.ok(updated);
    }

    @DeleteMapping("/{id}")
    public ResponseEntity<Void> delete(@PathVariable long id) {
        return directory.delete(id) ? ResponseEntity.noContent().build() : ResponseEntity.notFound().build();
    }

    @ExceptionHandler(IllegalArgumentException.class)
    public ResponseEntity<Map<String, String>> badInput(IllegalArgumentException error) {
        return ResponseEntity.badRequest().body(Collections.singletonMap("message", error.getMessage()));
    }

    @ExceptionHandler(IllegalStateException.class)
    public ResponseEntity<Map<String, String>> inUse(IllegalStateException error) {
        return ResponseEntity.status(HttpStatus.CONFLICT).body(Collections.singletonMap("message", error.getMessage()));
    }

    @Data
    public static class EditRecipient {
        private String name;
        private String mobile;
    }
}
