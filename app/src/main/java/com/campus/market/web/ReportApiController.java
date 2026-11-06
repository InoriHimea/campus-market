package com.campus.market.web;

import com.campus.market.service.ReportService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import org.springframework.data.domain.Page;
import org.springframework.http.*;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;
import java.util.List;

@RestController @RequestMapping("/api")
public class ReportApiController {
 private final ReportService reports;
 public ReportApiController(ReportService reports){this.reports=reports;}
 public record Decision(@NotNull Boolean upheld,@NotBlank String action,@NotBlank @Size(max=1000) String resolution){}
 public record AppealRequest(@NotBlank @Size(max=2000) String content){}
 public record AppealDecision(@NotNull Boolean approved,@NotBlank @Size(max=1000) String resolution){}
 @ResponseStatus(HttpStatus.CREATED)
 @PostMapping(value="/reports",consumes=MediaType.MULTIPART_FORM_DATA_VALUE)
 public ReportService.ReportDto submit(@RequestParam String targetType,@RequestParam Long targetId,@RequestParam String reason,@RequestParam(required=false) MultipartFile evidence){return reports.submit(CurrentUser.idOrNull(),targetType,targetId,reason,evidence);}
 @GetMapping("/my/reports") public List<ReportService.ReportDto> mine(){return reports.mine(CurrentUser.idOrNull());}
 @GetMapping("/my/penalties") public List<ReportService.ReportDto> penalties(){return reports.penalties(CurrentUser.idOrNull());}
 @GetMapping("/reports/{id:\\d+}") public ReportService.ReportDto detail(@PathVariable Long id){return reports.detail(CurrentUser.idOrNull(),id);}
 @GetMapping("/reports/{id:\\d+}/evidence") public ResponseEntity<byte[]> evidence(@PathVariable Long id){return ChatApiController.privateImage(reports.evidence(CurrentUser.idOrNull(),id));}
 @GetMapping("/admin/reports") public Page<ReportService.ReportDto> page(@RequestParam(defaultValue="0") int page,@RequestParam(defaultValue="PENDING") String status){return reports.page(CurrentUser.idOrNull(),page,status);}
 @PostMapping("/admin/reports/{id:\\d+}/resolve") public ReportService.ReportDto resolve(@PathVariable Long id,@Valid @RequestBody Decision r){return reports.resolve(CurrentUser.idOrNull(),id,r.upheld(),r.action(),r.resolution());}
 @ResponseStatus(HttpStatus.CREATED)
 @PostMapping("/reports/{id:\\d+}/appeals") public ReportService.AppealDto appeal(@PathVariable Long id,@Valid @RequestBody AppealRequest r){return reports.appeal(CurrentUser.idOrNull(),id,r.content());}
 @GetMapping("/admin/appeals") public Page<ReportService.AppealDto> appeals(@RequestParam(defaultValue="0") int page,@RequestParam(defaultValue="PENDING") String status){return reports.appeals(CurrentUser.idOrNull(),page,status);}
 @PostMapping("/admin/appeals/{id:\\d+}/resolve") public ReportService.AppealDto resolveAppeal(@PathVariable Long id,@Valid @RequestBody AppealDecision r){return reports.resolveAppeal(CurrentUser.idOrNull(),id,r.approved(),r.resolution());}
}
