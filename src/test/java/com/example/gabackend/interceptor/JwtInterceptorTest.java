package com.example.gabackend.interceptor;
import com.example.gabackend.model.User;
import com.example.gabackend.service.AccessService;
import com.example.gabackend.util.JwtUtil;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.jsonwebtoken.Claims;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.*;
import java.util.*;
import static org.mockito.Mockito.*;
import static org.junit.jupiter.api.Assertions.*;
class JwtInterceptorTest {
 @Test void projectBillingRequiresBothPermissions() throws Exception {
  var jwt=mock(JwtUtil.class);var access=mock(AccessService.class);var claims=mock(Claims.class);var user=new User();
  when(jwt.extractClaims("token")).thenReturn(claims);when(claims.getSubject()).thenReturn("tester");
  when(claims.get("ver",Integer.class)).thenReturn(0);when(access.user("tester")).thenReturn(Optional.of(user));
  var interceptor=new JwtInterceptor(jwt,access,new ObjectMapper());
  for(var path:List.of("/api/projects/receivables-preview","/api/projects/with-receivables")){
   for(var permissions:List.of(Set.of("projects.edit"),Set.of("ledger.edit"),Set.of("projects.edit","ledger.edit"))){
    when(access.permissions(user)).thenReturn(permissions);
    var req=new MockHttpServletRequest("POST",path);req.addHeader("Authorization","Bearer token");
    var res=new MockHttpServletResponse();
    assertEquals(permissions.size()==2,interceptor.preHandle(req,res,new Object()));
    if(permissions.size()!=2)assertEquals(403,res.getStatus());
   }
  }
 }

 @Test void tabsAreCheckedForBothAliasesAndExports() throws Exception {
  var jwt=mock(JwtUtil.class);var access=mock(AccessService.class);var claims=mock(Claims.class);
  var user=new User();when(jwt.extractClaims("token")).thenReturn(claims);
  when(claims.getSubject()).thenReturn("tester");when(claims.get("ver",Integer.class)).thenReturn(0);
  when(access.user("tester")).thenReturn(Optional.of(user));
  when(access.permissions(user)).thenReturn(Set.of("ledger.view","ledger.export","ledger.tab.due"));
  var interceptor=new JwtInterceptor(jwt,access,new ObjectMapper());
  for(String path:List.of("/api/bills","/api/receivables","/api/bills/export","/api/receivables/export")){
   for(String tab:List.of("due","all","unpaid","invalid","")){
    var req=new MockHttpServletRequest("GET",path);req.addHeader("Authorization","Bearer token");
    if(!tab.isEmpty())req.addParameter("tab",tab);
    var res=new MockHttpServletResponse();
    assertEquals(tab.equals("due"),interceptor.preHandle(req,res,new Object()));
    if(!tab.equals("due"))assertEquals(tab.equals("invalid")?400:403,res.getStatus());
   }
  }
 }
 @Test void comparisonEndpointsRequireLedgerPermissions() throws Exception {
  var jwt=mock(JwtUtil.class);var access=mock(AccessService.class);var claims=mock(Claims.class);var user=new User();
  when(jwt.extractClaims("token")).thenReturn(claims);when(claims.getSubject()).thenReturn("tester");
  when(claims.get("ver",Integer.class)).thenReturn(0);when(access.user("tester")).thenReturn(Optional.of(user));
  var interceptor=new JwtInterceptor(jwt,access,new ObjectMapper());
  for(String suffix:List.of("","/","/id/refresh","/id/status-differences","/id/offline-only","/id/same-name")){
   String method=suffix.contains("differences")||suffix.contains("offline-only")||suffix.contains("same-name")?"GET":"POST";
   String required=method.equals("GET")?"ledger.view":"ledger.edit";
   for(var permissions:List.of(Set.<String>of(),Set.of("ledger.view"),Set.of("ledger.edit"))){
    when(access.permissions(user)).thenReturn(permissions);
    var req=new MockHttpServletRequest(method,"/api/receivable-import/comparisons"+suffix);req.addHeader("Authorization","Bearer token");
    var res=new MockHttpServletResponse();
    assertEquals(permissions.contains(required),interceptor.preHandle(req,res,new Object()));
    if(!permissions.contains(required))assertEquals(403,res.getStatus());
   }
  }
  var req=new MockHttpServletRequest("POST","/api/receivable-import/comparisons");
  var res=new MockHttpServletResponse();
  assertFalse(interceptor.preHandle(req,res,new Object()));assertEquals(401,res.getStatus());
 }
 @Test void tabPermissionAddsOnlyMenuView(){
  assertEquals(Set.of("ledger.view","ledger.tab.due"),AccessService.normalize(Set.of("ledger.tab.due")));
 }
}
