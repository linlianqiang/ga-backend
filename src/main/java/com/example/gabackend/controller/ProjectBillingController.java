package com.example.gabackend.controller;
import com.example.gabackend.common.Result;
import com.example.gabackend.dto.ProjectBillingRequest;
import com.example.gabackend.service.ProjectBillingService;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/projects")
public class ProjectBillingController {
    private final ProjectBillingService service;
    public ProjectBillingController(ProjectBillingService service){this.service=service;}
    @PostMapping("/receivables-preview")
    public Result<?> preview(@RequestBody ProjectBillingRequest request){return Result.success(service.preview(request));}
    @PostMapping("/with-receivables")
    public Result<?> create(@RequestBody ProjectBillingRequest request){return Result.success(service.create(request));}
}
