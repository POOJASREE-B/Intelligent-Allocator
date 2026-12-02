package com.intelligentallocator.web;

import com.fasterxml.jackson.databind.JsonNode;
import com.intelligentallocator.domain.DocumentKind;
import com.intelligentallocator.dto.AuthDtos.MessageOut;
import com.intelligentallocator.dto.EmployeeDtos.DocumentOut;
import com.intelligentallocator.dto.EmployeeDtos.EmployeeSkillIn;
import com.intelligentallocator.dto.EmployeeDtos.EmployeeSkillOut;
import com.intelligentallocator.dto.EmployeeDtos.MySummaryOut;
import com.intelligentallocator.dto.EmployeeDtos.ProfileOut;
import com.intelligentallocator.dto.EmployeeDtos.SuggestionOut;
import com.intelligentallocator.dto.PartialBody;
import com.intelligentallocator.dto.ProblemDtos.AllocationOut;
import com.intelligentallocator.dto.ProblemDtos.RespondIn;
import com.intelligentallocator.exception.ApiException;
import com.intelligentallocator.security.AuthUser;
import com.intelligentallocator.service.AllocationService;
import com.intelligentallocator.service.DocumentService;
import com.intelligentallocator.service.EmployeeProfileService;
import java.io.IOException;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

/** Everything an employee does with their own profile, skills, documents and requests. */
@RestController
@RequestMapping("/api/me")
@PreAuthorize("hasRole('EMPLOYEE')")
public class MeController {
    private final EmployeeProfileService profile;
    private final DocumentService documents;
    private final AllocationService allocations;

    public MeController(EmployeeProfileService profile, DocumentService documents, AllocationService allocations) {
        this.profile = profile;
        this.documents = documents;
        this.allocations = allocations;
    }

    // ------------------------------------------------------------------------------------------------ profile
    @GetMapping("/profile")
    public ProfileOut getProfile(@AuthenticationPrincipal AuthUser me) { return profile.getProfile(me); }

    @PutMapping("/profile")
    public ProfileOut updateProfile(@AuthenticationPrincipal AuthUser me, @RequestBody JsonNode body) { return profile.updateProfile(me, PartialBody.of(body)); }

    @GetMapping("/summary")
    public MySummaryOut summary(@AuthenticationPrincipal AuthUser me) { return profile.summary(me); }

    // ------------------------------------------------------------------------------------------------ skills
    @GetMapping("/skills")
    public List<EmployeeSkillOut> skills(@AuthenticationPrincipal AuthUser me) { return profile.listSkills(me); }

    @PostMapping("/skills") @ResponseStatus(HttpStatus.CREATED)
    public EmployeeSkillOut addSkill(@AuthenticationPrincipal AuthUser me, @RequestBody EmployeeSkillIn in) { return profile.addSkill(me, in); }

    @PutMapping("/skills/{id}")
    public EmployeeSkillOut updateSkill(@AuthenticationPrincipal AuthUser me, @PathVariable long id, @RequestBody JsonNode body) { return profile.updateSkill(me, id, PartialBody.of(body)); }

    @DeleteMapping("/skills/{id}")
    public MessageOut deleteSkill(@AuthenticationPrincipal AuthUser me, @PathVariable long id) { return profile.deleteSkill(me, id); }

    // ------------------------------------------------------------------------------------------------ documents
    @GetMapping("/documents")
    public List<DocumentOut> listDocuments(@AuthenticationPrincipal AuthUser me) { return documents.list(me); }

    @PostMapping(path = "/documents", consumes = "multipart/form-data") @ResponseStatus(HttpStatus.CREATED) @RateLimit(value = "upload", perMinute = 20)
    public DocumentOut upload(@AuthenticationPrincipal AuthUser me, @RequestParam("file") MultipartFile file, @RequestParam(required = false) DocumentKind kind,
                              @RequestParam(defaultValue = "") String title, @RequestParam(name = "shared_with_employers", defaultValue = "true") boolean shared,
                              @RequestParam(name = "employee_skill_id", required = false) Long employeeSkillId) {
        if (title.length() > 200) throw ApiException.unprocessable("title: must be at most 200 characters");
        try {
            return documents.upload(me, file.getBytes(), file.getOriginalFilename(), file.getContentType(), kind, title, shared, employeeSkillId);
        } catch (IOException e) {
            throw ApiException.badRequest("The file could not be read");
        }
    }

    @GetMapping("/documents/{id}")
    public DocumentOut getDocument(@AuthenticationPrincipal AuthUser me, @PathVariable long id) { return documents.get(me, id); }

    @PatchMapping("/documents/{id}")
    public DocumentOut updateDocument(@AuthenticationPrincipal AuthUser me, @PathVariable long id, @RequestBody JsonNode body) { return documents.update(me, id, PartialBody.of(body)); }

    @DeleteMapping("/documents/{id}")
    public MessageOut deleteDocument(@AuthenticationPrincipal AuthUser me, @PathVariable long id) { return documents.delete(me, id); }

    @GetMapping("/documents/{id}/download")
    public ResponseEntity<byte[]> download(@AuthenticationPrincipal AuthUser me, @PathVariable long id) { return FileResponses.attachment(documents.download(me, id)); }

    @GetMapping("/suggestions")
    public List<SuggestionOut> suggestions(@AuthenticationPrincipal AuthUser me) { return documents.suggestionsFor(me); }

    // ------------------------------------------------------------------------------------------------ requests to join projects
    @GetMapping("/allocations")
    public List<AllocationOut> myAllocations(@AuthenticationPrincipal AuthUser me) { return allocations.mine(me); }

    @PostMapping("/allocations/{id}/respond")
    public AllocationOut respond(@AuthenticationPrincipal AuthUser me, @PathVariable long id, @RequestBody RespondIn in) {
        in.validate();
        return allocations.respond(me, id, in.accept());
    }
}
