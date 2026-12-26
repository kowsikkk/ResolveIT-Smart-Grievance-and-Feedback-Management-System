package org.example.springapp.controller;

import org.example.springapp.entity.Complaint;
import org.example.springapp.entity.User;
import org.example.springapp.repository.ComplaintRepository;
import org.example.springapp.repository.UserRepository;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.bind.annotation.RequestMethod;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;

@RestController
@RequestMapping("/api/complaints")
@CrossOrigin(
        origins = {
                "http://localhost:3000",
                "https://resolveit-frontend-swart.vercel.app"
        },
        methods = {
                RequestMethod.GET,
                RequestMethod.POST,
                RequestMethod.PUT,
                RequestMethod.DELETE,
                RequestMethod.OPTIONS
        }
)
public class ComplaintController {
    
    private static final String UPLOAD_DIR = "uploads";
    private static final int MAX_FILENAME_LENGTH = 100;
    private static final Set<String> ALLOWED_EXTENSIONS = Set.of(
            ".jpg", ".jpeg", ".png", ".gif", ".bmp", ".webp",
            ".mp4", ".mov", ".avi", ".webm", ".mkv",
            ".pdf", ".doc", ".docx", ".txt"
    );

    @Autowired
    private ComplaintRepository complaintRepository;
    
    @Autowired
    private UserRepository userRepository;
    
    @PostMapping("/submit")
    public ResponseEntity<?> submitComplaint(
            @RequestParam("subject") String subject,
            @RequestParam("description") String description,
            @RequestParam("submissionType") String submissionType,
            @RequestParam(value = "category", required = false) String category,
            @RequestParam(value = "priority", required = false) String priority,
            @RequestParam(value = "userId", required = false) Long userId,
            @RequestParam(value = "files", required = false) MultipartFile[] files) {
        
        Complaint complaint = new Complaint();
        complaint.setSubject(subject);
        complaint.setDescription(description);
        complaint.setSubmissionType(submissionType);
        if (category != null) complaint.setCategory(category);
        if (priority != null) complaint.setPriority(priority);
        
        if ("Public".equals(submissionType) && userId != null) {
            User user = userRepository.findById(userId).orElse(null);
            complaint.setUser(user);
        }

        if (files != null && files.length > 0) {
            StringBuilder filePaths = new StringBuilder();
            Path baseDir = Paths.get(UPLOAD_DIR).toAbsolutePath().normalize();

            try {
                Files.createDirectories(baseDir);
            } catch (IOException e) {
                return ResponseEntity.internalServerError()
                        .body(new ComplaintResponse("Unable to prepare upload directory", null));
            }

            for (MultipartFile file : files) {
                if (file != null && !file.isEmpty()) {
                    try {
                        String safeOriginalName = sanitizeFilename(file.getOriginalFilename());
                        if (!hasAllowedExtension(safeOriginalName)) {
                            return ResponseEntity.badRequest()
                                    .body(new ComplaintResponse("Unsupported file type uploaded", null));
                        }

                        String fileName = UUID.randomUUID() + "_" + safeOriginalName;
                        Path targetPath = baseDir.resolve(fileName).normalize();
                        if (!targetPath.startsWith(baseDir)) {
                            return ResponseEntity.badRequest()
                                    .body(new ComplaintResponse("Invalid file path", null));
                        }

                        Files.write(targetPath, file.getBytes());

                        if (!filePaths.isEmpty()) {
                            filePaths.append(",");
                        }
                        filePaths.append(fileName);
                    } catch (IOException e) {
                        return ResponseEntity.badRequest().body(new ComplaintResponse("File upload failed", null));
                    }
                }
            }

            if (!filePaths.isEmpty()) {
                complaint.setAttachmentPath(filePaths.toString());
            }
        }
        
        Complaint saved = complaintRepository.save(complaint);
        return ResponseEntity.ok(new ComplaintResponse("Complaint submitted successfully", saved.getId()));
    }
    
    @GetMapping("/user/{userId}")
    public ResponseEntity<List<Complaint>> getUserComplaints(@PathVariable Long userId) {
        List<Complaint> complaints = complaintRepository.findByUserIdOrderByCreatedAtDesc(userId);
        return ResponseEntity.ok(complaints);
    }
    
    @GetMapping("/{id}")
    public ResponseEntity<Complaint> getComplaintById(@PathVariable Long id) {
        Complaint complaint = complaintRepository.findById(id).orElse(null);
        if (complaint == null) {
            return ResponseEntity.notFound().build();
        }
        return ResponseEntity.ok(complaint);
    }
    
    @PutMapping("/{id}")
    public ResponseEntity<?> updateComplaint(@PathVariable Long id, @RequestBody Complaint updatedComplaint) {
        Complaint complaint = complaintRepository.findById(id).orElse(null);
        if (complaint == null) {
            return ResponseEntity.notFound().build();
        }
        
        if (updatedComplaint.getSubject() != null) complaint.setSubject(updatedComplaint.getSubject());
        if (updatedComplaint.getDescription() != null) complaint.setDescription(updatedComplaint.getDescription());
        if (updatedComplaint.getCategory() != null) complaint.setCategory(updatedComplaint.getCategory());
        if (updatedComplaint.getPriority() != null) complaint.setPriority(updatedComplaint.getPriority());
        
        complaintRepository.save(complaint);
        return ResponseEntity.ok(new ComplaintResponse("Complaint updated successfully", id));
    }
    
    @PutMapping("/{id}/withdraw")
    public ResponseEntity<?> withdrawComplaint(@PathVariable Long id) {
        Complaint complaint = complaintRepository.findById(id).orElse(null);
        if (complaint == null) {
            return ResponseEntity.notFound().build();
        }
        
        complaint.setStatus("WITHDRAWN");
        complaintRepository.save(complaint);
        
        return ResponseEntity.ok(new ComplaintResponse("Complaint withdrawn successfully", id));
    }

    static String sanitizeFilename(String originalFilename) {
        if (originalFilename == null || originalFilename.isBlank()) {
            return "attachment";
        }
        String withoutNulls = originalFilename.replace("\0", "");
        int lastSlash = Math.max(withoutNulls.lastIndexOf('/'), withoutNulls.lastIndexOf('\\'));
        String baseName = lastSlash >= 0 ? withoutNulls.substring(lastSlash + 1) : withoutNulls;
        baseName = baseName.replace("..", "").trim();
        baseName = baseName.replaceAll("[^A-Za-z0-9._-]", "_");
        while (baseName.startsWith(".") || baseName.startsWith("_")) {
            baseName = baseName.substring(1);
        }
        if (baseName.isEmpty()) {
            return "attachment";
        }
        if (baseName.length() > MAX_FILENAME_LENGTH) {
            int dot = baseName.lastIndexOf('.');
            if (dot > 0 && baseName.length() - dot <= 10) {
                String ext = baseName.substring(dot);
                baseName = baseName.substring(0, MAX_FILENAME_LENGTH - ext.length()) + ext;
            } else {
                baseName = baseName.substring(0, MAX_FILENAME_LENGTH);
            }
        }
        return baseName;
    }

    static boolean hasAllowedExtension(String filename) {
        if (filename == null) {
            return false;
        }
        int dot = filename.lastIndexOf('.');
        if (dot <= 0 || dot == filename.length() - 1) {
            return false;
        }
        String ext = filename.substring(dot).toLowerCase(Locale.ROOT);
        return ALLOWED_EXTENSIONS.contains(ext);
    }

    static class ComplaintResponse {
        public String message;
        public Long complaintId;
        
        public ComplaintResponse(String message, Long complaintId) {
            this.message = message;
            this.complaintId = complaintId;
        }
    }
}