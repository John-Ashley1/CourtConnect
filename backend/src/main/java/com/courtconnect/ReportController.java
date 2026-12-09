package com.courtconnect;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import java.util.List;

/** Reports and administration (FR-006, FR-061 – FR-066). Every endpoint is limited to the matching role (FR-064). */
@RestController
public class ReportController {
  private final ReportService reports; private final AdminService admin;
  public ReportController(ReportService reports, AdminService admin){ this.reports = reports; this.admin = admin; }

  /** Facility administrator: own facilities only. GET /api/reports/facility?days=7|30|90&facilityId= */
  @GetMapping("/api/reports/facility") @PreAuthorize("hasRole('FACILITY_ADMIN')")
  public ReportService.FacilityReport facility(@AuthenticationPrincipal User me, @RequestParam(defaultValue="7") int days,
                                               @RequestParam(required=false) Long facilityId){
    return reports.facilityReport(me, days, facilityId);
  }

  @GetMapping("/api/admin/summary") @PreAuthorize("hasRole('SYSTEM_ADMIN')")
  public ReportService.SystemSummary summary(@RequestParam(defaultValue="30") int days){ return reports.systemSummary(days); }

  @GetMapping("/api/admin/facilities") @PreAuthorize("hasRole('SYSTEM_ADMIN')")
  public List<ReportService.AdminFacility> facilities(){ return reports.allFacilities(); }

  @GetMapping("/api/admin/users") @PreAuthorize("hasRole('SYSTEM_ADMIN')")
  public List<AdminService.AdminUserDto> users(@AuthenticationPrincipal User me){ return admin.list(me); }

  /** { role } or { status }. */
  @PatchMapping("/api/admin/users/{userId}") @PreAuthorize("hasRole('SYSTEM_ADMIN')")
  public AdminService.AdminUserDto change(@AuthenticationPrincipal User me, @PathVariable Long userId, @jakarta.validation.Valid @RequestBody AdminService.UserChange c){
    return admin.change(me, userId, c);
  }
}
