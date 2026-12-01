package com.example.gabackend.controller;
import com.example.gabackend.common.Result;
import com.example.gabackend.repository.AuditLogRepository;
import org.springframework.data.domain.*;
import org.springframework.web.bind.annotation.*;
import java.util.Map;
@RestController
@RequestMapping("/api/audit-logs")
public class AuditController {
 private final AuditLogRepository logs;
 public AuditController(AuditLogRepository logs){this.logs=logs;}
 @GetMapping public Result<?> list(@RequestParam(defaultValue="1",name="page") int page,@RequestParam(defaultValue="20",name="size") int size){
  var result=logs.findAll(PageRequest.of(Math.max(0,page-1),Math.max(1,Math.min(100,size)),Sort.by(Sort.Direction.DESC,"id")));
  return Result.success(Map.of("items",result.getContent(),"total",result.getTotalElements()));
 }
}
