package com.intelligentallocator.web;

import com.intelligentallocator.dto.EmployeeDtos.EmployeeDetailOut;
import com.intelligentallocator.dto.EmployeeDtos.EmployeePageOut;
import com.intelligentallocator.exception.ApiException;
import com.intelligentallocator.security.AuthUser;
import com.intelligentallocator.service.DirectoryService;
import java.util.List;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** The employer's view of the workforce: who is available and what they can do. */
@RestController
@RequestMapping("/api/employees")
@PreAuthorize("hasRole('EMPLOYER')")
public class DirectoryController {
    private final DirectoryService directory;

    public DirectoryController(DirectoryService directory) { this.directory = directory; }

    @GetMapping @RateLimit(value = "directory", perMinute = 120)
    public EmployeePageOut list(@RequestParam(required = false) String q, @RequestParam(name = "skill", required = false) List<Long> skills,
                                @RequestParam(name = "min_level", required = false) String minLevel,
                                @RequestParam(name = "min_available_hours", required = false) Integer minAvailableHours,
                                @RequestParam(defaultValue = "name") String sort, @RequestParam(defaultValue = "1") int page, @RequestParam(defaultValue = "12") int size) {
        Q.maxLen("q", q, 100);
        Q.maxLen("min_level", minLevel, 40);
        if (minAvailableHours != null) Q.range("min_available_hours", minAvailableHours, 0, 80);
        if (!sort.matches("name|available|experience")) throw ApiException.unprocessable("sort: must be name, available or experience");
        return directory.list(new DirectoryService.Filter(q, skills, minLevel, minAvailableHours, sort, Q.range("page", page, 1, 100000), Q.range("size", size, 1, 50)));
    }

    @GetMapping("/{id}")
    public EmployeeDetailOut detail(@AuthenticationPrincipal AuthUser me, @PathVariable long id) { return directory.detail(me, id); }

    @GetMapping("/{id}/documents/{documentId}/download")
    public ResponseEntity<byte[]> download(@AuthenticationPrincipal AuthUser me, @PathVariable long id, @PathVariable long documentId) {
        return FileResponses.attachment(directory.download(me, id, documentId));
    }
}
