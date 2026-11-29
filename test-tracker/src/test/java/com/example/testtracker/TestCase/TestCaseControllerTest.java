package com.example.testtracker.TestCase;

import com.example.testtracker.AccountLogin.AccountLogin;
import com.example.testtracker.Folder.FolderRepository;
import com.example.testtracker.Folder.FolderTestCase;
import com.example.testtracker.Folder.FolderTestCaseId;
import com.example.testtracker.Folder.FolderTestCaseRepository;
import com.example.testtracker.auth.AccountLoginPrincipal;
import com.example.testtracker.auth.AccountUserDetailsService;
import com.example.testtracker.config.SecurityConfig;
import jakarta.validation.Validator;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(TestCaseController.class)
@Import({SecurityConfig.class, TestCaseService.class})
class TestCaseControllerTest {
    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private Validator validator;

    @MockitoBean
    private AccountUserDetailsService userDetailsService;

    @MockitoBean
    private TestCaseRepository repository;

    @MockitoBean
    private FolderRepository folderRepository;

    @MockitoBean
    private FolderTestCaseRepository folderTestCaseRepository;

    private final UUID accountId = UUID.randomUUID();
    private final UUID loginId = UUID.randomUUID();
    private final UUID testCaseId = UUID.randomUUID();

    private AccountLoginPrincipal principal() {
        var login = new AccountLogin(accountId, "tester@example.com", "encoded-password");
        ReflectionTestUtils.setField(login, "id", loginId);
        return new AccountLoginPrincipal(login);
    }

    private void saveValidTestCase() {
        when(repository.save(any(TestCase.class))).thenAnswer(invocation -> {
            TestCase saved = invocation.getArgument(0);
            var violations = validator.validate(saved);
            assertTrue(violations.isEmpty(), () -> "Invalid entity: " + violations);
            ReflectionTestUtils.setField(saved, "id", testCaseId);
            return saved;
        });
    }

    @Test
    void creationUsesSignedInAccountAndCreatorInsteadOfClientSuppliedIds() throws Exception {
        saveValidTestCase();

        mockMvc.perform(post("/api/testcases")
                        .with(user(principal()))
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "title": "Create a test case",
                                  "priority": "HIGH",
                                  "status": "READY",
                                  "tags": ["smoke", "login"],
                                  "accountId": "%s",
                                  "createdByLoginId": "%s"
                                }
                                """.formatted(UUID.randomUUID(), UUID.randomUUID())))
                .andExpect(status().isCreated())
                .andExpect(header().string("Location", "/api/testcases/" + testCaseId))
                .andExpect(jsonPath("$.accountId").value(accountId.toString()))
                .andExpect(jsonPath("$.createdByLoginId").value(loginId.toString()))
                .andExpect(jsonPath("$.priority").value("HIGH"))
                .andExpect(jsonPath("$.status").value("READY"))
                .andExpect(jsonPath("$.tags[0]").value("smoke"))
                .andExpect(jsonPath("$.tags[1]").value("login"));
    }

    @Test
    void creationAllowsOmittedTagsAndUsesDefaults() throws Exception {
        saveValidTestCase();

        mockMvc.perform(post("/api/testcases")
                        .with(user(principal()))
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"title\": \"Minimal test case\"}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.accountId").value(accountId.toString()))
                .andExpect(jsonPath("$.priority").value("MEDIUM"))
                .andExpect(jsonPath("$.status").value("DRAFT"))
                .andExpect(jsonPath("$.tags").isEmpty());
    }

    @Test
    void creationRejectsBlankTagBeforeSaving() throws Exception {
        mockMvc.perform(post("/api/testcases")
                        .with(user(principal()))
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"title\": \"Test case\", \"tags\": [\"test\", \"\"]}"))
                .andExpect(status().isBadRequest());
        verifyNoInteractions(repository);
    }

    @Test
    void creationFilesTestCaseInEachRequestedFolderOnce() throws Exception {
        saveValidTestCase();
        UUID firstFolderId = UUID.randomUUID();
        UUID secondFolderId = UUID.randomUUID();
        when(folderRepository.countByAccountIdAndIdIn(accountId, Set.of(firstFolderId, secondFolderId)))
                .thenReturn(2L);

        mockMvc.perform(post("/api/testcases")
                        .with(user(principal()))
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "title": "Filed test case",
                                  "folderIds": ["%s", "%s", "%s"]
                                }
                                """.formatted(firstFolderId, secondFolderId, firstFolderId)))
                .andExpect(status().isCreated());

        @SuppressWarnings("unchecked")
        ArgumentCaptor<List<FolderTestCase>> links = ArgumentCaptor.forClass(List.class);
        verify(folderTestCaseRepository).saveAll(links.capture());
        List<FolderTestCase> savedLinks = links.getValue();
        assertEquals(2, savedLinks.size());
        assertEquals(new FolderTestCaseId(firstFolderId, testCaseId), savedLinks.get(0).getId());
        assertEquals(new FolderTestCaseId(secondFolderId, testCaseId), savedLinks.get(1).getId());
        assertTrue(savedLinks.stream().allMatch(link -> accountId.equals(link.getAccountId())));
    }

    @Test
    void creationWithAnotherAccountsFolderReturnsNotFoundAndSavesNothing() throws Exception {
        UUID ownFolderId = UUID.randomUUID();
        UUID otherAccountsFolderId = UUID.randomUUID();
        // Only one of the two folders belongs to the signed-in account
        when(folderRepository.countByAccountIdAndIdIn(accountId, Set.of(ownFolderId, otherAccountsFolderId)))
                .thenReturn(1L);

        mockMvc.perform(post("/api/testcases")
                        .with(user(principal()))
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "title": "Filed test case",
                                  "folderIds": ["%s", "%s"]
                                }
                                """.formatted(ownFolderId, otherAccountsFolderId)))
                .andExpect(status().isNotFound());
        verify(repository, never()).save(any());
        verifyNoInteractions(folderTestCaseRepository);
    }

    @Test
    void creationRejectsNullFolderIdBeforeSaving() throws Exception {
        mockMvc.perform(post("/api/testcases")
                        .with(user(principal()))
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"title\": \"Test case\", \"folderIds\": [null]}"))
                .andExpect(status().isBadRequest());
        verifyNoInteractions(repository, folderRepository, folderTestCaseRepository);
    }

    @Test
    void creationStillRequiresCsrfToken() throws Exception {
        mockMvc.perform(post("/api/testcases")
                        .with(user(principal()))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"title\": \"Test case\"}"))
                .andExpect(status().isForbidden());
        verifyNoInteractions(repository);
    }

    @Test
    void creationStillRequiresAuthentication() throws Exception {
        mockMvc.perform(post("/api/testcases")
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"title\": \"Test case\"}"))
                .andExpect(status().isUnauthorized());
        verifyNoInteractions(repository);
    }

    private TestCase testCase(UUID id, UUID ownerAccountId) {
        TestCase testCase = new TestCase();
        ReflectionTestUtils.setField(testCase, "id", id);
        testCase.setAccountId(ownerAccountId);
        testCase.setTitle("Test case");
        return testCase;
    }

    @Test
    void listingOnlyReturnsSignedInAccountsTestCases() throws Exception {
        TestCase ownTestCase = testCase(testCaseId, accountId);
        TestCase otherAccountsTestCase = testCase(UUID.randomUUID(), UUID.randomUUID());
        when(repository.findAll(any(Pageable.class)))
                .thenReturn(new PageImpl<>(List.of(ownTestCase, otherAccountsTestCase)));
        when(repository.findByAccountId(eq(accountId), any(Pageable.class)))
                .thenReturn(new PageImpl<>(List.of(ownTestCase)));

        mockMvc.perform(get("/api/testcases").with(user(principal())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content.length()").value(1))
                .andExpect(jsonPath("$.content[0].id").value(testCaseId.toString()));
    }

    @Test
    void listingWithFolderIdOnlyReturnsTestCasesInThatFolder() throws Exception {
        UUID folderId = UUID.randomUUID();
        TestCase inFolder = testCase(testCaseId, accountId);
        TestCase notInFolder = testCase(UUID.randomUUID(), accountId);
        when(repository.findByAccountId(eq(accountId), any(Pageable.class)))
                .thenReturn(new PageImpl<>(List.of(inFolder, notInFolder)));
        when(repository.findByAccountIdInFolder(eq(accountId), eq(folderId), any(Pageable.class)))
                .thenReturn(new PageImpl<>(List.of(inFolder)));

        mockMvc.perform(get("/api/testcases")
                        .param("folderId", folderId.toString())
                        .with(user(principal())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content.length()").value(1))
                .andExpect(jsonPath("$.content[0].id").value(testCaseId.toString()));
    }

    @Test
    void listingWithInvalidFolderIdReturnsBadRequest() throws Exception {
        mockMvc.perform(get("/api/testcases")
                        .param("folderId", "not-a-uuid")
                        .with(user(principal())))
                .andExpect(status().isBadRequest());
        verifyNoInteractions(repository);
    }

    @Test
    void fetchingOwnTestCaseByIdSucceeds() throws Exception {
        when(repository.findByIdAndAccountId(testCaseId, accountId))
                .thenReturn(Optional.of(testCase(testCaseId, accountId)));

        mockMvc.perform(get("/api/testcases/" + testCaseId).with(user(principal())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(testCaseId.toString()));
    }

    @Test
    void fetchingAnotherAccountsTestCaseByIdReturnsNotFound() throws Exception {
        // The test case exists, but it belongs to a different account
        when(repository.findById(testCaseId))
                .thenReturn(Optional.of(testCase(testCaseId, UUID.randomUUID())));

        mockMvc.perform(get("/api/testcases/" + testCaseId).with(user(principal())))
                .andExpect(status().isNotFound());
    }

    @Test
    void listingStillRequiresAuthentication() throws Exception {
        mockMvc.perform(get("/api/testcases"))
                .andExpect(status().isUnauthorized());
        verifyNoInteractions(repository);
    }

    private TestCase existingTestCase() {
        TestCase existing = testCase(testCaseId, accountId);
        existing.setCreatedByLoginId(loginId);
        existing.setDescription("Old description");
        existing.setPreconditions("Old preconditions");
        existing.setExpectedResults("Old results");
        existing.setPriority(TestCasePriority.HIGH);
        existing.setStatus(TestCaseStatus.READY);
        existing.setTags(new String[] {"old"});
        when(repository.findByIdAndAccountId(testCaseId, accountId)).thenReturn(Optional.of(existing));
        return existing;
    }

    private FolderTestCase linkTo(UUID folderId) {
        return new FolderTestCase(folderId, testCaseId, accountId);
    }

    private static List<UUID> folderIdsOf(List<FolderTestCase> links) {
        return links.stream().map(link -> link.getId().folderId()).toList();
    }

    @SuppressWarnings("unchecked")
    private List<FolderTestCase> addedLinks() {
        ArgumentCaptor<List<FolderTestCase>> links = ArgumentCaptor.forClass(List.class);
        verify(folderTestCaseRepository).saveAll(links.capture());
        return links.getValue();
    }

    @SuppressWarnings("unchecked")
    private List<FolderTestCase> removedLinks() {
        ArgumentCaptor<List<FolderTestCase>> links = ArgumentCaptor.forClass(List.class);
        verify(folderTestCaseRepository).deleteAll(links.capture());
        return links.getValue();
    }

    private ResultActions performUpdate(String body) throws Exception {
        return mockMvc.perform(put("/api/testcases/" + testCaseId)
                .with(user(principal()))
                .with(csrf())
                .contentType(MediaType.APPLICATION_JSON)
                .content(body));
    }

    @Test
    void updateReplacesFieldsButIgnoresClientSuppliedIds() throws Exception {
        existingTestCase();

        performUpdate("""
                {
                  "title": "New title",
                  "description": "New description",
                  "preconditions": "New preconditions",
                  "expectedResults": "New results",
                  "priority": "LOW",
                  "status": "ARCHIVED",
                  "tags": ["smoke", "login"],
                  "folderIds": [],
                  "id": "%s",
                  "accountId": "%s",
                  "createdByLoginId": "%s"
                }
                """.formatted(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(testCaseId.toString()))
                .andExpect(jsonPath("$.accountId").value(accountId.toString()))
                .andExpect(jsonPath("$.createdByLoginId").value(loginId.toString()))
                .andExpect(jsonPath("$.title").value("New title"))
                .andExpect(jsonPath("$.description").value("New description"))
                .andExpect(jsonPath("$.preconditions").value("New preconditions"))
                .andExpect(jsonPath("$.expectedResults").value("New results"))
                .andExpect(jsonPath("$.priority").value("LOW"))
                .andExpect(jsonPath("$.status").value("ARCHIVED"))
                .andExpect(jsonPath("$.tags.length()").value(2))
                .andExpect(jsonPath("$.tags[0]").value("smoke"))
                .andExpect(jsonPath("$.tags[1]").value("login"));
    }

    @Test
    void updateClearsOmittedFieldsButKeepsPriorityAndStatus() throws Exception {
        existingTestCase();

        performUpdate("{\"title\": \"New title\", \"folderIds\": []}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.description").isEmpty())
                .andExpect(jsonPath("$.preconditions").isEmpty())
                .andExpect(jsonPath("$.expectedResults").isEmpty())
                .andExpect(jsonPath("$.tags").isEmpty())
                .andExpect(jsonPath("$.priority").value("HIGH"))
                .andExpect(jsonPath("$.status").value("READY"));
    }

    @Test
    void updateOnlyTouchesTheFolderLinksThatChanged() throws Exception {
        existingTestCase();
        UUID keptFolderId = UUID.randomUUID();
        UUID removedFolderId = UUID.randomUUID();
        UUID addedFolderId = UUID.randomUUID();
        when(folderTestCaseRepository.findByIdTestCaseIdAndAccountId(testCaseId, accountId))
                .thenReturn(List.of(linkTo(keptFolderId), linkTo(removedFolderId)));
        when(folderRepository.countByAccountIdAndIdIn(accountId, Set.of(keptFolderId, addedFolderId)))
                .thenReturn(2L);

        // The added folder is listed twice, but must only be linked once
        performUpdate("""
                {"title": "New title", "folderIds": ["%s", "%s", "%s"]}
                """.formatted(keptFolderId, addedFolderId, addedFolderId))
                .andExpect(status().isOk());

        List<FolderTestCase> added = addedLinks();
        assertEquals(1, added.size());
        assertEquals(new FolderTestCaseId(addedFolderId, testCaseId), added.get(0).getId());
        assertEquals(accountId, added.get(0).getAccountId());
        assertEquals(List.of(removedFolderId), folderIdsOf(removedLinks()));
    }

    @Test
    void updateWithEmptyFolderListTakesTestCaseOutOfEveryFolder() throws Exception {
        existingTestCase();
        UUID firstFolderId = UUID.randomUUID();
        UUID secondFolderId = UUID.randomUUID();
        when(folderTestCaseRepository.findByIdTestCaseIdAndAccountId(testCaseId, accountId))
                .thenReturn(List.of(linkTo(firstFolderId), linkTo(secondFolderId)));

        performUpdate("{\"title\": \"New title\", \"folderIds\": []}")
                .andExpect(status().isOk());

        assertEquals(List.of(firstFolderId, secondFolderId), folderIdsOf(removedLinks()));
        assertTrue(addedLinks().isEmpty());
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "{\"title\": \" \", \"folderIds\": []}",
            "{\"folderIds\": []}",
            "{\"title\": \"Test case\"}",
            "{\"title\": \"Test case\", \"folderIds\": null}",
            "{\"title\": \"Test case\", \"folderIds\": [null]}",
            "{\"title\": \"Test case\", \"folderIds\": [], \"tags\": [\"test\", \"\"]}"
    })
    void updateRejectsInvalidRequestBeforeLoadingTestCase(String body) throws Exception {
        performUpdate(body).andExpect(status().isBadRequest());
        verifyNoInteractions(repository, folderRepository, folderTestCaseRepository);
    }

    @Test
    void updatingAnotherAccountsTestCaseReturnsNotFoundAndChangesNothing() throws Exception {
        // The test case exists, but it belongs to a different account
        TestCase otherAccountsTestCase = testCase(testCaseId, UUID.randomUUID());
        when(repository.findById(testCaseId)).thenReturn(Optional.of(otherAccountsTestCase));

        performUpdate("{\"title\": \"New title\", \"folderIds\": []}")
                .andExpect(status().isNotFound());
        assertEquals("Test case", otherAccountsTestCase.getTitle());
        verify(repository, never()).save(any());
        verifyNoInteractions(folderTestCaseRepository);
    }

    @Test
    void updateWithAnotherAccountsFolderReturnsNotFoundAndChangesNothing() throws Exception {
        TestCase existing = existingTestCase();
        UUID ownFolderId = UUID.randomUUID();
        UUID otherAccountsFolderId = UUID.randomUUID();
        // Only one of the two folders belongs to the signed-in account
        when(folderRepository.countByAccountIdAndIdIn(accountId, Set.of(ownFolderId, otherAccountsFolderId)))
                .thenReturn(1L);

        performUpdate("""
                {"title": "New title", "folderIds": ["%s", "%s"]}
                """.formatted(ownFolderId, otherAccountsFolderId))
                .andExpect(status().isNotFound());
        assertEquals("Test case", existing.getTitle());
        verify(repository, never()).save(any());
        verifyNoInteractions(folderTestCaseRepository);
    }

    @Test
    void updateStillRequiresCsrfToken() throws Exception {
        mockMvc.perform(put("/api/testcases/" + testCaseId)
                        .with(user(principal()))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"title\": \"New title\", \"folderIds\": []}"))
                .andExpect(status().isForbidden());
        verifyNoInteractions(repository);
    }

    @Test
    void updateStillRequiresAuthentication() throws Exception {
        mockMvc.perform(put("/api/testcases/" + testCaseId)
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"title\": \"New title\", \"folderIds\": []}"))
                .andExpect(status().isUnauthorized());
        verifyNoInteractions(repository);
    }

    @Test
    void fetchingFolderIdsReturnsEveryFolderTheTestCaseIsIn() throws Exception {
        UUID firstFolderId = UUID.randomUUID();
        UUID secondFolderId = UUID.randomUUID();
        when(repository.existsByIdAndAccountId(testCaseId, accountId)).thenReturn(true);
        when(folderTestCaseRepository.findByIdTestCaseIdAndAccountId(testCaseId, accountId))
                .thenReturn(List.of(linkTo(firstFolderId), linkTo(secondFolderId)));

        mockMvc.perform(get("/api/testcases/" + testCaseId + "/folders").with(user(principal())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(2))
                .andExpect(jsonPath("$[0]").value(firstFolderId.toString()))
                .andExpect(jsonPath("$[1]").value(secondFolderId.toString()));
    }

    @Test
    void fetchingFolderIdsOfUnfiledTestCaseReturnsEmptyList() throws Exception {
        when(repository.existsByIdAndAccountId(testCaseId, accountId)).thenReturn(true);

        mockMvc.perform(get("/api/testcases/" + testCaseId + "/folders").with(user(principal())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(0));
    }

    @Test
    void fetchingFolderIdsOfAnotherAccountsTestCaseReturnsNotFound() throws Exception {
        // The test case exists, but it belongs to a different account
        when(repository.existsById(testCaseId)).thenReturn(true);

        mockMvc.perform(get("/api/testcases/" + testCaseId + "/folders").with(user(principal())))
                .andExpect(status().isNotFound());
        verifyNoInteractions(folderTestCaseRepository);
    }

    @Test
    void fetchingFolderIdsStillRequiresAuthentication() throws Exception {
        mockMvc.perform(get("/api/testcases/" + testCaseId + "/folders"))
                .andExpect(status().isUnauthorized());
        verifyNoInteractions(repository, folderTestCaseRepository);
    }

    @Test
    void deletingOwnTestCaseSucceeds() throws Exception {
        TestCase testCase = testCase(testCaseId, accountId);
        when(repository.findByIdAndAccountId(testCaseId, accountId)).thenReturn(Optional.of(testCase));

        mockMvc.perform(delete("/api/testcases/" + testCaseId).with(user(principal())).with(csrf()))
                .andExpect(status().isNoContent());
        verify(repository).delete(testCase);
    }

    @Test
    void deletingAnotherAccountsTestCaseReturnsNotFound() throws Exception {
        // The test case exists, but it belongs to a different account
        when(repository.findById(testCaseId))
                .thenReturn(Optional.of(testCase(testCaseId, UUID.randomUUID())));

        mockMvc.perform(delete("/api/testcases/" + testCaseId).with(user(principal())).with(csrf()))
                .andExpect(status().isNotFound());
        verify(repository, never()).delete(any());
    }

    @Test
    void deletionStillRequiresCsrfToken() throws Exception {
        mockMvc.perform(delete("/api/testcases/" + testCaseId).with(user(principal())))
                .andExpect(status().isForbidden());
        verifyNoInteractions(repository);
    }

    @Test
    void deletionStillRequiresAuthentication() throws Exception {
        mockMvc.perform(delete("/api/testcases/" + testCaseId).with(csrf()))
                .andExpect(status().isUnauthorized());
        verifyNoInteractions(repository);
    }
}
