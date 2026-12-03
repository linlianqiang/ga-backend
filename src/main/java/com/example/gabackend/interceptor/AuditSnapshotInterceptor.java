package com.example.gabackend.interceptor;
import com.example.gabackend.repository.*;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.http.*;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.HandlerInterceptor;
@Component
public class AuditSnapshotInterceptor implements HandlerInterceptor {
 private final FireProjectRepository projects;
 private final ReceivableRepository bills;
 private final ReceiptRepository receipts;
 private final ObjectMapper mapper;
 public AuditSnapshotInterceptor(FireProjectRepository p,ReceivableRepository b,ReceiptRepository r,ObjectMapper m){projects=p;bills=b;receipts=r;mapper=m;}
 public boolean preHandle(HttpServletRequest req,HttpServletResponse res,Object handler){
  if(!java.util.Set.of("PUT","PATCH","DELETE").contains(req.getMethod()))return true;
  var match=java.util.regex.Pattern.compile("/api/(projects|bills|receivables|receipts)/(\\d+)").matcher(req.getRequestURI().substring(req.getContextPath().length()));
  if(match.matches()){
   long id=Long.parseLong(match.group(2));
   Object old=switch(match.group(1)){case "projects"->projects.findSnapshotById(id).orElse(null);case "receipts"->receipts.findById(id).orElse(null);default->bills.findSnapshotById(id).orElse(null);};
   if(old!=null)req.setAttribute("auditBefore",mapper.valueToTree(old));
  }
  return true;
 }
}
