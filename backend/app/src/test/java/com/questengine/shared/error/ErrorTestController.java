package com.questengine.shared.error;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import java.util.Map;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import jakarta.validation.Valid;

/** Fails in every way the envelope has to cover. Test code only. */
@RestController
@RequestMapping("/api/test")
public class ErrorTestController {

    public static final String SECRET = "secret-internal-detail";

    record Body(@NotBlank String title, @Min(1) int minutes) {
    }

    @PostMapping("/body")
    void body(@Valid @RequestBody Body body) {
    }

    @GetMapping("/param")
    void param(@RequestParam @Min(1) @Max(5) int page) {
    }

    @GetMapping("/missing")
    void missing() {
        throw ApiException.notFound("That roadmap was not found.");
    }

    @GetMapping("/conflict")
    void conflict() {
        throw ApiException.conflict("The node is locked.", Map.of("state", "LOCKED"));
    }

    @GetMapping("/duplicate")
    void duplicate() {
        throw new DuplicateKeyException(SECRET);
    }

    @GetMapping("/integrity")
    void integrity() {
        throw new DataIntegrityViolationException(SECRET);
    }

    @GetMapping("/unexpected")
    void unexpected() {
        throw new IllegalStateException(SECRET);
    }
}
