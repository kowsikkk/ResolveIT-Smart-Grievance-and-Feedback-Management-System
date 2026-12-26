package org.example.springapp.controller;

import org.example.springapp.entity.Complaint;
import org.example.springapp.entity.User;
import org.example.springapp.repository.ComplaintRepository;
import org.example.springapp.repository.UserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Optional;

import static org.hamcrest.Matchers.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@ExtendWith(MockitoExtension.class)
class ComplaintControllerTest {

    private MockMvc mockMvc;

    @Mock
    private ComplaintRepository complaintRepository;

    @Mock
    private UserRepository userRepository;

    @InjectMocks
    private ComplaintController complaintController;

    @BeforeEach
    void setUp() {
        mockMvc = MockMvcBuilders.standaloneSetup(complaintController).build();
    }

    @Test
    void sanitizeFilenameRemovesTraversalAndUnsafeCharacters() {
        assertEquals("photo.png", ComplaintController.sanitizeFilename("../../etc/photo.png"));
        assertEquals("photo.png", ComplaintController.sanitizeFilename("..\\..\\windows\\photo.png"));
        assertEquals("my_report__1_.pdf", ComplaintController.sanitizeFilename("my report (1).pdf"));
        assertEquals("evil.png", ComplaintController.sanitizeFilename("..evil\0.png"));
        assertEquals("attachment", ComplaintController.sanitizeFilename("...///"));
    }

    @Test
    void extensionAllowlistAllowsLegitimateFilesAndBlocksDangerousTypes() {
        assertTrue(ComplaintController.hasAllowedExtension("photo.jpg"));
        assertTrue(ComplaintController.hasAllowedExtension("evidence.PDF"));
        assertTrue(ComplaintController.hasAllowedExtension("notes.docx"));
        assertFalse(ComplaintController.hasAllowedExtension("payload.html"));
        assertFalse(ComplaintController.hasAllowedExtension("xss.svg"));
        assertFalse(ComplaintController.hasAllowedExtension("script.js"));
        assertFalse(ComplaintController.hasAllowedExtension("run.exe"));
    }

    @Test
    void submitComplaintRejectsDangerousAttachmentTypes() throws Exception {
        MockMultipartFile htmlFile = new MockMultipartFile(
                "files", "exploit.html", "text/html", "<script>alert(1)</script>".getBytes()
        );

        mockMvc.perform(multipart("/api/complaints/submit")
                        .file(htmlFile)
                        .param("subject", "Test")
                        .param("description", "Desc")
                        .param("submissionType", "Anonymous"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("Unsupported file type uploaded"));

        verify(complaintRepository, never()).save(any());
    }

    @Test
    void submitComplaintSanitizesLegitimateAttachmentAndCleansUp() throws Exception {
        MockMultipartFile safeFile = new MockMultipartFile(
                "files", "../../evidence photo.png", "image/png", new byte[]{1, 2, 3}
        );

        final String[] savedAttachment = new String[1];
        when(complaintRepository.save(any(Complaint.class))).thenAnswer(inv -> {
            Complaint c = inv.getArgument(0);
            c.setId(42L);
            savedAttachment[0] = c.getAttachmentPath();
            return c;
        });

        try {
            mockMvc.perform(multipart("/api/complaints/submit")
                            .file(safeFile)
                            .param("subject", "Broken Pipe")
                            .param("description", "Water leak")
                            .param("submissionType", "Anonymous"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.complaintId").value(42));

            assertNotNull(savedAttachment[0]);
            assertFalse(savedAttachment[0].contains(".."));
            assertFalse(savedAttachment[0].contains("/"));
            assertFalse(savedAttachment[0].contains("\\"));
            assertTrue(savedAttachment[0].endsWith("_evidence_photo.png"));
        } finally {
            if (savedAttachment[0] != null) {
                Path written = Paths.get("uploads").resolve(savedAttachment[0]).toAbsolutePath().normalize();
                Files.deleteIfExists(written);
            }
        }
    }

    @Test
    void getComplaintByIdDoesNotExposeUserPasswordHash() throws Exception {
        User owner = new User();
        owner.setId(1L);
        owner.setUsername("alice");
        owner.setEmail("alice@example.com");
        owner.setPassword("$2a$10$hiddenbcryptpasswordhash");
        owner.setRole("user");

        Complaint complaint = new Complaint();
        complaint.setId(7L);
        complaint.setSubject("Outage");
        complaint.setUser(owner);

        when(complaintRepository.findById(7L)).thenReturn(Optional.of(complaint));

        mockMvc.perform(get("/api/complaints/7"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.user.username").value("alice"))
                .andExpect(content().string(not(containsString("password"))))
                .andExpect(content().string(not(containsString("hiddenbcryptpasswordhash"))));
    }
}
