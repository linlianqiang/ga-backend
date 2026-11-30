package com.example.gabackend.controller;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import com.example.gabackend.model.FireProject;
import com.example.gabackend.repository.FireProjectRepository;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.*;
import java.math.BigDecimal;
import java.time.LocalDate;
class FireProjectControllerTest {
 @Test void multipleNamesUseExactOrMatchingBeforePagination() throws Exception {
 var r=mock(FireProjectRepository.class);var rows=new ArrayList<FireProject>();
 for(var name:List.of("甲项目","乙,项目","甲项目二")){var p=new FireProject();p.setId((long)rows.size()+1);p.setProjectName(name);rows.add(p);}
 when(r.findAll()).thenReturn(rows);
 var c=new FireProjectController(r,mock(com.example.gabackend.service.ProjectLinks.class));
 var mvc=org.springframework.test.web.servlet.setup.MockMvcBuilders.standaloneSetup(c).build();
 mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get("/api/projects/page").param("projectNames","甲项目","乙,项目","甲项目").param("size","1"))
 .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath("$.data.total").value(2))
 .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath("$.data.items[0].name").value("乙,项目"));
 mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get("/api/projects").param("projectNames","甲项目","乙,项目").param("name","甲"))
 .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath("$.data.length()").value(1));
 mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get("/api/projects").param("projectNames",""))
 .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath("$.data.length()").value(3));
 }

 @Test void renewalWindowFiltersBeforePagination(){
 var today=LocalDate.now(java.time.ZoneId.of("Asia/Shanghai"));
 var r=mock(FireProjectRepository.class);
 var c=new FireProjectController(r,mock(com.example.gabackend.service.ProjectLinks.class));
 for(int months=1;months<=3;months++){
 var end=today.plusMonths(months);var rows=new ArrayList<FireProject>();
 for(var date:List.of(today.minusDays(1),today,end,end.plusDays(1),today)){
 var p=new FireProject();p.setId((long)rows.size()+1);p.projectType="QUANZHOU";p.contractEnd=date;rows.add(p);
 }
 rows.get(4).projectType="TERMINATED";var missing=new FireProject();missing.setId(6L);rows.add(missing);
 when(r.findAll()).thenReturn(rows);
 assertEquals(List.of(rows.get(0),rows.get(1),rows.get(2)),c.list(Map.of("renewalMonths",""+months)).getData());
 var data=(Map<?,?>)c.page(Map.of("renewalMonths",""+months,"size","1")).getData();
 assertEquals(3,data.get("total"));assertEquals(List.of(rows.get(0)),data.get("items"));
 assertEquals(3,((Map<?,?>)data.get("summary")).get("projectCount"));
 var second=(Map<?,?>)c.page(Map.of("renewalMonths",""+months,"size","1","page","2")).getData();
 assertEquals(List.of(rows.get(1)),second.get("items"));
 assertEquals(6,((List<?>)c.list(Map.of("renewalMonths","")).getData()).size());
 }
 for(var invalid:List.of("0","4","-1","abc"))assertEquals(400,c.list(Map.of("renewalMonths",invalid)).getCode());
 }

 @Test void terminateOnlyOnExplicitRequest(){
 var r=mock(FireProjectRepository.class);var links=mock(com.example.gabackend.service.ProjectLinks.class);
 var c=new FireProjectController(r,links);var p=new FireProject();p.setId(1L);p.projectType="XIAMEN";p.company="厦门";p.contractEnd=LocalDate.now(java.time.ZoneId.of("Asia/Shanghai")).minusDays(1);
 assertEquals("已到期",p.getWarning());assertEquals("XIAMEN",p.projectType);
 when(r.findById(1L)).thenReturn(Optional.of(p));when(r.save(p)).thenReturn(p);
 assertEquals(200,c.terminate(1L).getCode());assertEquals("TERMINATED",p.projectType);assertEquals("已终止",p.getWarning());assertEquals("厦门",p.company);
 assertEquals(200,c.terminate(1L).getCode());verify(r,times(1)).save(p);verifyNoInteractions(links);
 assertEquals(404,c.terminate(2L).getCode());
 }

 @Test void remainingDaysAndOrdering(){
 var today=LocalDate.now(java.time.ZoneId.of("Asia/Shanghai"));
 var projects=new ArrayList<FireProject>();
 for(int i=0;i<4;i++){var p=new FireProject();p.setId((long)i+1);projects.add(p);}
 projects.get(0).contractEnd=today.plusDays(10);
 projects.get(1).contractEnd=today;
 projects.get(2).contractEnd=today.minusDays(2);
 assertEquals(10L,projects.get(0).getRemainingDays());
 assertEquals(0L,projects.get(1).getRemainingDays());
 assertEquals(-2L,projects.get(2).getRemainingDays());
 assertNull(projects.get(3).getRemainingDays());
 var r=mock(FireProjectRepository.class);when(r.findAll()).thenReturn(projects);
 var c=new FireProjectController(r,mock(com.example.gabackend.service.ProjectLinks.class));
 assertEquals(List.of(projects.get(2),projects.get(1),projects.get(0),projects.get(3)),c.list(Map.of()).getData());
 var data=(Map<?,?>)c.page(Map.of("size","1","page","2")).getData();
 assertEquals(List.of(projects.get(1)),data.get("items"));
 }

 @Test void frontendFieldsBind() throws Exception {var p=new ObjectMapper().readValue("{\"name\":\"测试项目\",\"property\":\"物业\",\"owner\":\"负责人\",\"category\":\"厦门分公司\"}",FireProject.class);assertEquals("测试项目",p.getProjectName());assertEquals("负责人",p.getMaintenanceLeader());assertEquals("XIAMEN",p.projectType);}
 @Test void rejectsInvalidRangeAndPagination(){var c=new FireProjectController(mock(FireProjectRepository.class),mock(com.example.gabackend.service.ProjectLinks.class));assertEquals(400,c.page(Map.of("page","0")).getCode());assertEquals(400,c.list(Map.of("termStart","2026-12-01","termEnd","2026-01-01")).getCode());assertEquals(400,c.list(Map.of("areaMin","bad")).getCode());}
 @Test void filteredSummaryIncludesAllPages(){var r=mock(FireProjectRepository.class);var a=new FireProject();a.setId(1L);a.setProjectName("甲");a.projectType="QUANZHOU";a.contractAmount=new BigDecimal("100");var b=new FireProject();b.setId(2L);b.setProjectName("乙");b.projectType="QUANZHOU";b.contractAmount=new BigDecimal("200");when(r.findAll()).thenReturn(List.of(a,b));var result=new FireProjectController(r,mock(com.example.gabackend.service.ProjectLinks.class)).page(Map.of("projectType","QUANZHOU","size","1"));var data=(Map<?,?>)result.getData();assertEquals(2,data.get("total"));assertEquals(1,((List<?>)data.get("items")).size());assertEquals(new BigDecimal("300"),((Map<?,?>)data.get("summary")).get("contractAmount"));}
 @Test void rejectsInvalidProject(){var r=mock(FireProjectRepository.class);var c=new FireProjectController(r,mock(com.example.gabackend.service.ProjectLinks.class));assertEquals(400,c.create(new FireProject()).getCode());var p=new FireProject();p.setProjectName("甲");p.contractStart=LocalDate.of(2026,2,1);p.contractEnd=LocalDate.of(2026,1,1);assertEquals(400,c.create(p).getCode());verifyNoInteractions(r);}
 @Test void updatePreservesProvenance(){var r=mock(FireProjectRepository.class);var old=new FireProject();old.sourceKey="original";when(r.findById(1L)).thenReturn(Optional.of(old));when(r.save(any())).thenAnswer(i->i.getArgument(0));var p=new FireProject();p.setProjectName("甲");p.sourceKey="forged";assertEquals(200,new FireProjectController(r,mock(com.example.gabackend.service.ProjectLinks.class)).update(1L,p).getCode());assertEquals("original",p.sourceKey);}
}
