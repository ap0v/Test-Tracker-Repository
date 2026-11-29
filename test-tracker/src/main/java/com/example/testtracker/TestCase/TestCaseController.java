package com.example.testtracker.TestCase;

import java.net.URI;
import java.util.List;
import java.util.UUID;

import jakarta.validation.Valid;

import com.example.testtracker.auth.AccountLoginPrincipal;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.web.PageableDefault;
import org.springframework.data.web.PagedModel;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

@RestController 
@RequestMapping ("/api/testcases")
public class TestCaseController {
    private final TestCaseService testCaseService;

    public TestCaseController(TestCaseService testCaseService) {
        this.testCaseService = testCaseService;
    }

    @PostMapping
    public ResponseEntity<TestCase> createTestCase(
            @Valid @RequestBody CreateTestCaseRequest request,
            @AuthenticationPrincipal AccountLoginPrincipal principal) {
        TestCase saved = testCaseService.createTestCase(request, principal.getAccountId(), principal.getLoginId());
        return ResponseEntity.created(URI.create("/api/testcases/" + saved.getId())).body(saved);
    }

    @GetMapping
    public PagedModel<TestCase> getAllTestCases(
            @RequestParam(name = "folderId", required = false) UUID folderId,
            @PageableDefault(
                size = 20,
                sort = {"createdAt", "id"},
                direction = Sort.Direction.DESC
            ) Pageable pageable,
            @AuthenticationPrincipal AccountLoginPrincipal principal) {

        return new PagedModel<>(testCaseService.findAll(principal.getAccountId(), folderId, pageable));
    }

    @GetMapping("/{id}")
    public ResponseEntity<TestCase> getTestCaseById(
            @PathVariable("id") UUID id,
            @AuthenticationPrincipal AccountLoginPrincipal principal) {
        return testCaseService.findById(id, principal.getAccountId())
                .map(ResponseEntity::ok)
                .orElse(ResponseEntity.notFound().build());
    }

    // Ids of the folders the test case is directly in; empty when it is in none
    @GetMapping("/{id}/folders")
    public List<UUID> getFolderIds(
            @PathVariable("id") UUID id,
            @AuthenticationPrincipal AccountLoginPrincipal principal) {
        return testCaseService.findFolderIds(id, principal.getAccountId());
    }

    // Replaces the test case's fields and its full folder list
    @PutMapping("/{id}")
    public TestCase updateTestCase(
            @PathVariable("id") UUID id,
            @Valid @RequestBody UpdateTestCaseRequest request,
            @AuthenticationPrincipal AccountLoginPrincipal principal) {
        return testCaseService.updateTestCase(id, request, principal.getAccountId());
    }

    @DeleteMapping("/{id}")
    public ResponseEntity<Void> deleteTestCase(
        @PathVariable("id") UUID id, 
        @AuthenticationPrincipal AccountLoginPrincipal principal
    ) {
        testCaseService.deleteTestCase(id, principal.getAccountId());
        return ResponseEntity.noContent().build();
    }

}
