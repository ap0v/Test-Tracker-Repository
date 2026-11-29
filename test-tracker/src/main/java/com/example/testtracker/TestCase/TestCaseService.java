package com.example.testtracker.TestCase;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;

import com.example.testtracker.Folder.FolderRepository;
import com.example.testtracker.Folder.FolderTestCase;
import com.example.testtracker.Folder.FolderTestCaseRepository;

@Service
@Transactional(readOnly = true)
public class TestCaseService {
    private final TestCaseRepository repository;
    private final FolderRepository folderRepository;
    private final FolderTestCaseRepository folderTestCaseRepository;

    public TestCaseService(
            TestCaseRepository repository,
            FolderRepository folderRepository,
            FolderTestCaseRepository folderTestCaseRepository) {
        this.repository = repository;
        this.folderRepository = folderRepository;
        this.folderTestCaseRepository = folderTestCaseRepository;
    }

    // The test case and its folder links are saved together, so a bad folder id leaves nothing behind
    @Transactional
    public TestCase createTestCase(
            @NotNull @Valid CreateTestCaseRequest request,
            UUID accountId,
            UUID createdByLoginId) {
        // A set, so listing the same folder twice still files the test case there only once
        Set<UUID> folderIds = request.folderIds() == null ? Set.of() : new LinkedHashSet<>(request.folderIds());
        requireFoldersExist(folderIds, accountId);

        TestCase testCase = new TestCase();

        testCase.setAccountId(accountId);
        testCase.setCreatedByLoginId(createdByLoginId);
        testCase.setTitle(request.title());
        testCase.setDescription(request.description());
        testCase.setPreconditions(request.preconditions());
        testCase.setExpectedResults(request.expectedResults());

        if (request.priority() != null) {
            testCase.setPriority(request.priority());
        }

        if (request.status() != null) {
            testCase.setStatus(request.status());
        }

        testCase.setTags(
            request.tags() == null ? new String[0] : request.tags().toArray(String[]::new)
        );

        TestCase saved = repository.save(testCase);
        folderTestCaseRepository.saveAll(folderIds.stream()
                .map(folderId -> new FolderTestCase(folderId, saved.getId(), accountId))
                .toList());
        return saved;
    }

    // The fields and folder links change together, so a bad folder id leaves the test case untouched
    @Transactional
    public TestCase updateTestCase(
            UUID id,
            @NotNull @Valid UpdateTestCaseRequest request,
            UUID accountId) {
        TestCase testCase = repository.findByIdAndAccountId(id, accountId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Test case not found"));

        // A set, so listing the same folder twice still files the test case there only once
        Set<UUID> folderIds = new LinkedHashSet<>(request.folderIds());
        requireFoldersExist(folderIds, accountId);

        testCase.setTitle(request.title());
        testCase.setDescription(request.description());
        testCase.setPreconditions(request.preconditions());
        testCase.setExpectedResults(request.expectedResults());

        if (request.priority() != null) {
            testCase.setPriority(request.priority());
        }

        if (request.status() != null) {
            testCase.setStatus(request.status());
        }

        testCase.setTags(
            request.tags() == null ? new String[0] : request.tags().toArray(String[]::new)
        );

        // Only remove the links that were unchecked and add the new ones; links that stay keep their addedAt.
        // Deleting and re-adding every link could fail, because Hibernate runs inserts before deletes
        List<FolderTestCase> currentLinks = folderTestCaseRepository.findByIdTestCaseIdAndAccountId(id, accountId);
        Set<UUID> currentFolderIds = currentLinks.stream()
                .map(link -> link.getId().folderId())
                .collect(Collectors.toSet());

        folderTestCaseRepository.deleteAll(currentLinks.stream()
                .filter(link -> !folderIds.contains(link.getId().folderId()))
                .toList());
        folderTestCaseRepository.saveAll(folderIds.stream()
                .filter(folderId -> !currentFolderIds.contains(folderId))
                .map(folderId -> new FolderTestCase(folderId, id, accountId))
                .toList());

        // Already managed, so the changes are written when the transaction commits; no save() needed
        return testCase;
    }

    private void requireFoldersExist(Set<UUID> folderIds, UUID accountId) {
        if (!folderIds.isEmpty() && folderRepository.countByAccountIdAndIdIn(accountId, folderIds) != folderIds.size()) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Folder not found");
        }
    }

    @Transactional
    public void deleteTestCase(UUID id, UUID accountId) {
        TestCase testCase = repository.findByIdAndAccountId(id, accountId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Test case not found"));
        repository.delete(testCase);
    }

    public Page<TestCase> findAll(UUID accountId, UUID folderId, Pageable pageable) {
        if (folderId == null) {
            return repository.findByAccountId(accountId, pageable);
        }
        return repository.findByAccountIdInFolder(accountId, folderId, pageable);
    }

    public Optional<TestCase> findById(UUID id, UUID accountId) {
        return repository.findByIdAndAccountId(id, accountId);
    }

    public List<UUID> findFolderIds(UUID id, UUID accountId) {
        // Without this check, a missing test case would look like one that is in no folders
        if (!existsForAccount(id, accountId)) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Test case not found");
        }
        return folderTestCaseRepository.findByIdTestCaseIdAndAccountId(id, accountId).stream()
                .map(link -> link.getId().folderId())
                .toList();
    }

    public boolean existsForAccount(UUID id, UUID accountId) {
        return repository.existsByIdAndAccountId(id, accountId);
    }
}
