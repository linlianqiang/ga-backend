package com.example.gabackend.controller;
import com.example.gabackend.common.Result;
import com.example.gabackend.service.ReceivableComparisonService;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.http.ResponseEntity;
import java.util.Map;
@RestController
@RequestMapping("/api/receivable-import/comparisons")
public class ReceivableComparisonController {
    private final ReceivableComparisonService service;
    public ReceivableComparisonController(ReceivableComparisonService service){this.service=service;}
    @PostMapping({"","/"}) public Result<?> create(@RequestParam("file") MultipartFile file){return Result.success(service.create(file));}
    @PostMapping("/{comparisonId}/refresh") public Result<?> refresh(@PathVariable("comparisonId") String id){return Result.success(service.refresh(id));}
    @GetMapping("/{comparisonId}/status-differences") public Result<?> differences(@PathVariable("comparisonId") String id,@RequestParam(name="page",defaultValue="1") int page,@RequestParam(name="pageSize",defaultValue="20") int size){return Result.success(service.page(id,true,page,size));}
    @GetMapping("/{comparisonId}/offline-only") public Result<?> offline(@PathVariable("comparisonId") String id,@RequestParam(name="page",defaultValue="1") int page,@RequestParam(name="pageSize",defaultValue="20") int size){return Result.success(service.page(id,false,page,size));}
    @GetMapping("/{comparisonId}/same-name") public Result<?> sameName(@PathVariable("comparisonId") String id,@RequestParam("name") String name,@RequestParam(name="page",defaultValue="1") int page,@RequestParam(name="pageSize",defaultValue="20") int size){return Result.success(service.sameName(id,name,page,size));}
    public record SyncRequest(java.util.List<String> importRowIds) {}
    @PostMapping("/{comparisonId}/sync")
    public Result<?> sync(@PathVariable("comparisonId") String id, @RequestBody SyncRequest request) {
        return Result.success(service.sync(id, request.importRowIds()));
    }
    @ExceptionHandler(ReceivableComparisonService.Failure.class) public ResponseEntity<?> failure(ReceivableComparisonService.Failure e){return ResponseEntity.status(e.httpStatus).body(Map.of("code",e.code,"errors",e.errors));}
}
