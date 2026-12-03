package com.example.gabackend.interceptor;

import com.example.gabackend.model.*;
import com.example.gabackend.repository.*;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.*;
import java.util.Optional;
import static org.mockito.Mockito.*;
import static org.junit.jupiter.api.Assertions.*;

class AuditSnapshotInterceptorTest {
 @Test void auditReadsSnapshotsWithoutCallingLockingLookup() {
  var projects=mock(FireProjectRepository.class);
  var bills=mock(ReceivableRepository.class);
  var receipts=mock(ReceiptRepository.class);
  var project=new FireProject();project.setId(317L);project.setProjectName("旧名称");
  var bill=new Receivable();bill.id=317L;bill.name="旧名称";
  when(projects.findSnapshotById(317L)).thenReturn(Optional.of(project));
  when(bills.findSnapshotById(317L)).thenReturn(Optional.of(bill));
  var interceptor=new AuditSnapshotInterceptor(projects,bills,receipts,new ObjectMapper().findAndRegisterModules());
  for(String resource:new String[]{"projects","bills","receivables"}) {
   var request=new MockHttpServletRequest("PUT","/api/"+resource+"/317");
   assertTrue(interceptor.preHandle(request,new MockHttpServletResponse(),new Object()));
   assertNotNull(request.getAttribute("auditBefore"));
  }
  verify(projects,never()).findById(anyLong());
  verify(bills,never()).findById(anyLong());
 }
}
