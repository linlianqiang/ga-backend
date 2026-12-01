package com.example.gabackend.config;
import com.example.gabackend.common.Result;
import com.example.gabackend.model.*;
import com.example.gabackend.repository.AuditLogRepository;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.core.MethodParameter;
import org.springframework.http.*;
import org.springframework.http.converter.HttpMessageConverter;
import org.springframework.http.server.*;
import org.springframework.web.bind.annotation.ControllerAdvice;
import org.springframework.web.servlet.mvc.method.annotation.ResponseBodyAdvice;
import java.util.Set;
@ControllerAdvice
public class AuditResponseAdvice implements ResponseBodyAdvice<Object> {
 private final AuditLogRepository logs;
 private final ObjectMapper mapper;
 public AuditResponseAdvice(AuditLogRepository logs,ObjectMapper mapper){this.logs=logs;this.mapper=mapper;}
 public boolean supports(MethodParameter p,Class<? extends HttpMessageConverter<?>> c){return true;}
 public Object beforeBodyWrite(Object body,MethodParameter p,MediaType type,Class<? extends HttpMessageConverter<?>> c,ServerHttpRequest request,ServerHttpResponse response){
  if(!(request instanceof ServletServerHttpRequest servlet)||!(body instanceof Result<?> result)||!Integer.valueOf(200).equals(result.getCode()))return body;
  var req=servlet.getServletRequest();var method=req.getMethod();
  if(!Set.of("POST","PUT","DELETE","PATCH").contains(method))return body;
  String path=req.getRequestURI().substring(req.getContextPath().length());
  if(!path.matches("/api/(projects|bills|receivables|receipts)(/.*)?")||path.endsWith("receivables-preview"))return body;
  if(!(req.getAttribute("currentUser") instanceof User user))return body;
  var log=new AuditLog();log.actor=user.getUsername();log.module=path.startsWith("/api/projects")?"projects":"ledger";
  log.action=method.equals("DELETE")?"删除":method.equals("POST")?"新增":"编辑";
  log.record=path;
  var before=(com.fasterxml.jackson.databind.JsonNode)req.getAttribute("auditBefore");
  var after=mapper.valueToTree(result.getData());
  var record=method.equals("DELETE")?before:after;
  if(record!=null&&record.isObject()){
   String name=record.path("name").asText(record.path("projectName").asText(""));
   log.record=(name.isEmpty()?path:name+"（"+path+"）");
  }
  var fields=new java.util.LinkedHashSet<String>();
  if(before!=null)before.fieldNames().forEachRemaining(fields::add);
  if(after!=null)after.fieldNames().forEachRemaining(fields::add);
  var lines=new java.util.ArrayList<String>();
  for(String field:fields){
   if(java.util.Set.of("sourceRaw","sourceKey","sourceRow","sourceSheet").contains(field))continue;
   var old=before==null?null:before.get(field);var next=method.equals("DELETE")?null:after.get(field);
   if(!java.util.Objects.equals(old,next))lines.add(field+"："+display(old)+" → "+display(next));
  }
  log.changes=lines.isEmpty()?"操作成功":String.join("\n",lines);
  logs.save(log);return body;
 }
 private String display(com.fasterxml.jackson.databind.JsonNode value){return value==null||value.isNull()?"未填写":value.isValueNode()?value.asText():value.toString();}
}
