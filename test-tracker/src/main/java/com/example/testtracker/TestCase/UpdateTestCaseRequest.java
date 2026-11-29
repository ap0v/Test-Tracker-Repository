package com.example.testtracker.TestCase;

import java.util.List;
import java.util.UUID;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

// Replaces every field of the test case. Priority and status keep their current value when left out
public record UpdateTestCaseRequest(
    @NotBlank(message = "Title is required")
    String title,
    String description,
    String preconditions,
    String expectedResults,
    TestCasePriority priority,
    TestCaseStatus status,
    List<@NotBlank String> tags,
    // The test case's full folder list; an empty list takes it out of every folder
    @NotNull(message = "folderIds is required; send an empty list for no folders")
    List<@NotNull UUID> folderIds
) {
}