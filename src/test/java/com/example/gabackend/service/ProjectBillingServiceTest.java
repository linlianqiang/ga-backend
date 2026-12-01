package com.example.gabackend.service;

import com.example.gabackend.dto.ProjectBillingRequest;
import com.example.gabackend.dto.ProjectBillingRequest.Line;
import com.example.gabackend.model.*;
import com.example.gabackend.repository.*;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.context.annotation.*;
import org.springframework.transaction.annotation.*;
import org.springframework.boot.test.mock.mockito.SpyBean;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

@DataJpaTest(properties={"spring.datasource.url=jdbc:h2:mem:billing;DB_CLOSE_DELAY=-1;MODE=MySQL;NON_KEYWORDS=END,START,QUARTER,USER","spring.datasource.username=sa","spring.datasource.password=","spring.jpa.hibernate.ddl-auto=create-drop"})
@org.springframework.boot.test.autoconfigure.jdbc.AutoConfigureTestDatabase(replace=org.springframework.boot.test.autoconfigure.jdbc.AutoConfigureTestDatabase.Replace.NONE)
@Import({ProjectBillingService.class,ProjectLinks.class,ProjectBillingServiceTest.Config.class})
@Transactional(propagation=Propagation.NOT_SUPPORTED)
class ProjectBillingServiceTest {
 @org.springframework.boot.test.context.TestConfiguration static class Config {
  @Bean ObjectMapper mapper(){return new ObjectMapper().findAndRegisterModules().disable(com.fasterxml.jackson.databind.SerializationFeature.WRITE_DATES_AS_TIMESTAMPS);}
 }
 @Autowired ProjectBillingService service;
 @Autowired FireProjectRepository projects;
 @SpyBean ReceivableRepository bills;
 @Autowired ProjectCreationRepository requests;
 @AfterEach void clean(){reset(bills);bills.deleteAll();projects.deleteAll();requests.deleteAll();}
 ProjectBillingRequest draft(int months,String start,String end){
  var p=new FireProject();p.setProjectName("测试项目");p.contractAmount=new BigDecimal("120000.00");
  p.contractStart=LocalDate.parse(start);p.contractEnd=LocalDate.parse(end);
  return new ProjectBillingRequest(UUID.randomUUID().toString(),p,months,null);
 }
 @SuppressWarnings("unchecked") ProjectBillingRequest confirmed(ProjectBillingRequest r){
  return new ProjectBillingRequest(r.requestId(),r.project(),r.paymentCycleMonths(),(List<Line>)service.preview(r).get("receivables"));
 }
 @Test void explicitCycleOverridesSettlementAndMissingCycleIsInferred(){
  var r=draft(6,"2026-12-01","2027-11-30");
  r.project().settlement="月付";r.project().contractAmount=new BigDecimal("20000");
  var confirmed=confirmed(r);
  assertEquals(2,confirmed.receivables().size());
  assertEquals(LocalDate.parse("2027-05-31"),confirmed.receivables().get(0).end());
  assertEquals(0,new BigDecimal("10000").compareTo(confirmed.receivables().get(0).amount()));
  assertEquals(12,service.preview(new ProjectBillingRequest(r.requestId(),r.project(),null,null)).get("count"));
  assertThrows(IllegalArgumentException.class,()->service.preview(new ProjectBillingRequest(r.requestId(),r.project(),2,null)));
  assertEquals(2,service.create(confirmed).get("count").asInt());
  assertEquals("月付",projects.findAll().get(0).settlement);
 }
 @Test void cyclesAndMonthEnds(){
  for(int months:List.of(1,3,6,12)){
   var r=confirmed(draft(months,"2027-01-01","2027-12-31"));
   assertEquals(12/months,r.receivables().size());
   assertEquals(0,r.receivables().stream().map(Line::amount).reduce(BigDecimal.ZERO,BigDecimal::add).compareTo(r.project().contractAmount));
  }
  var r=confirmed(draft(1,"2028-01-31","2028-04-05"));
  assertEquals(LocalDate.parse("2028-02-28"),r.receivables().get(0).end());
  assertEquals(LocalDate.parse("2028-02-29"),r.receivables().get(1).start());
  assertEquals(LocalDate.parse("2028-03-30"),r.receivables().get(1).end());
  assertEquals(LocalDate.parse("2028-04-05"),r.receivables().get(2).end());
  assertEquals(0,projects.count());assertEquals(0,bills.count());
 }
 @Test void savesAndRetries(){
  var r=confirmed(draft(3,"2027-01-01","2027-12-31"));
  var first=service.create(r);
  // An actual HTTP retry supplies a fresh project without the generated ID.
  r.project().setId(null);
  assertEquals(first.toString(),service.create(r).toString());
  assertEquals(1,projects.count());assertEquals(4,bills.count());assertEquals(1,requests.count());
  assertTrue(bills.findAll().stream().allMatch(b->b.projectId.equals(first.get("project").get("id").asLong())&&"未开票".equals(b.status)));
 }
 @Test void rollsBackAfterSecondBillFails(){
  var r=confirmed(draft(3,"2027-01-01","2027-12-31"));
  var calls=new int[]{0};
  doAnswer(inv->{if(++calls[0]==2)throw new IllegalStateException("模拟第二条账期失败");var saved=bills.save((Receivable)inv.getArgument(0));bills.flush();return saved;}).when(bills).saveAndFlush(any(Receivable.class));
  assertThrows(RuntimeException.class,()->service.create(r));
  assertEquals(2,calls[0]);assertEquals(0,projects.count());assertEquals(0,bills.count());assertEquals(0,requests.count());
 }
 @Test void rejectsChangedRequestAndInvalidTotal(){
  var r=confirmed(draft(3,"2027-01-01","2027-12-31"));service.create(r);r.project().setId(null);
  r.project().note="changed";
  assertThrows(org.springframework.dao.DataIntegrityViolationException.class,()->service.create(r));
  var other=confirmed(draft(3,"2027-01-01","2027-12-31"));
  var lines=new ArrayList<>(other.receivables());var l=lines.get(0);
  lines.set(0,new Line(l.quarter(),l.start(),l.end(),BigDecimal.ZERO,null));
  var invalid=new ProjectBillingRequest(other.requestId(),other.project(),3,lines);
  assertThrows(IllegalArgumentException.class,()->service.create(invalid));
  assertEquals(1,projects.count());
 }
}
