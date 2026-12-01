package com.example.gabackend.controller;

import com.example.gabackend.common.Result;
import com.example.gabackend.service.ProjectComparisonService;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;
import java.util.*;

@RestController
@RequestMapping("/api/project-import/comparisons")
public class ProjectComparisonController {
    private final ProjectComparisonService service;
    public ProjectComparisonController(ProjectComparisonService service) { this.service=service; }
    @PostMapping public Result<?> create(@RequestParam("file") MultipartFile file) { return Result.success(service.create(file)); }
    @GetMapping("/{id}") public Result<?> summary(@PathVariable("id") String id) { return Result.success(service.summary(id)); }
    @PostMapping("/{id}/refresh") public Result<?> refresh(@PathVariable("id") String id) { return Result.success(service.refresh(id)); }
    @GetMapping("/{id}/online-only") public Result<?> online(@PathVariable("id") String id,@RequestParam(defaultValue="1",name="page") int page,@RequestParam(defaultValue="20",name="pageSize") int size) { return Result.success(service.page(id,true,page,size)); }
    @GetMapping("/{id}/offline-only") public Result<?> offline(@PathVariable("id") String id,@RequestParam(defaultValue="1",name="page") int page,@RequestParam(defaultValue="20",name="pageSize") int size) { return Result.success(service.page(id,false,page,size)); }
    @ExceptionHandler(ProjectComparisonService.InvalidImport.class) public Result<?> invalid(ProjectComparisonService.InvalidImport e) { return new Result<>(400,e.getMessage(),Map.of("errors",e.errors)); }
    @ExceptionHandler(IllegalArgumentException.class) public Result<?> invalid(IllegalArgumentException e) { return Result.error(400,e.getMessage()); }
    @ExceptionHandler(NoSuchElementException.class) public Result<?> missing(NoSuchElementException e) { return Result.error(404,e.getMessage()); }
}
