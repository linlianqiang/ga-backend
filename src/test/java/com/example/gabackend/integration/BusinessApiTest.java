package com.example.gabackend.integration;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;
import com.example.gabackend.model.*;
import com.example.gabackend.repository.*;
import com.example.gabackend.util.JwtUtil;
import com.example.gabackend.service.AccessService;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import static org.junit.jupiter.api.Assertions.*;
@SpringBootTest(properties={"spring.datasource.url=jdbc:h2:mem:api;MODE=MySQL;NON_KEYWORDS=USER,END,START;DB_CLOSE_DELAY=-1","spring.datasource.driver-class-name=org.h2.Driver","spring.datasource.username=sa","spring.datasource.password=","spring.jpa.hibernate.ddl-auto=create-drop","spring.jpa.show-sql=false","jwt.secret=test-only-secret-at-least-thirty-two-bytes","directory.bootstrap=false"})
@AutoConfigureMockMvc @Transactional
class BusinessApiTest {
 @Autowired MasterDataRepository masters;
 @Autowired MockMvc mvc;@Autowired UserRepository users;@Autowired AccessRoleRepository roles;@Autowired FireProjectRepository projects;@Autowired ReceivableRepository bills;@Autowired JwtUtil jwt;@Autowired ObjectMapper json;
 String token;User admin;
 @BeforeEach void setup(){admin=new User("admin","legacy-password","ADMIN");admin=users.saveAndFlush(admin);token=jwt.generateToken("admin","ADMIN",0);}
 @Test void deleteBillThroughAuditInterceptor() throws Exception {
 var bill=new Receivable();bill.name="删除回归测试";bill=bills.saveAndFlush(bill);
 mvc.perform(delete("/api/bills/"+bill.id).header("Authorization","Bearer "+token))
 .andExpect(status().isOk()).andExpect(jsonPath("$.code").value(200));
 assertFalse(bills.existsById(bill.id));
 }
 @Test void reportedProjectUpdatePayloadPersistsAndSyncsLinkedBill() throws Exception {
 var p=new FireProject();p.setProjectName("更新前");p=projects.saveAndFlush(p);
 var bill=new Receivable();bill.projectId=p.getId();bill.name="更新前";bill=bills.saveAndFlush(bill);
 String payload="""
 {"area":20000,"bankProject":null,"category":"总公司","company":"","contact":null,
 "contactPerson":null,"contactPhone":null,"contractAmount":20000,"contractEnd":"2027-12-02",
 "contractNo":"312313","contractStart":"2026-12-03","contractStatus":null,"contractTerm":null,
 "contractUploaded":false,"contractUploadedRaw":null,"fireHostModel":null,"followDate":null,
 "followStatus":null,"name":"测试项目","note":null,"owner":"郭云鹏","paymentNote":null,
 "platformPractitioner":null,"posted":null,"postedRaw":null,"projectNumber":null,"property":"万科",
 "region":null,"remainingDays":364,"renewalOwner":null,"settlement":"季度付款",
 "sharedAmountGroup":null,"sharedAmountRaw":null}
 """;
 mvc.perform(put("/api/projects/"+p.getId()).header("Authorization","Bearer "+token)
 .contentType("application/json").content(payload)).andExpect(status().isOk())
 .andExpect(jsonPath("$.code").value(200)).andExpect(jsonPath("$.data.name").value("测试项目"));
 assertEquals("测试项目",bills.findById(bill.id).orElseThrow().name);
 }
 @Test void projectNotesPersistIndependentlyAndRenewalRangeIncludesBoundaries() throws Exception {
 String body="{\"name\":\"备注测试\",\"note\":\"续约中\",\"paymentNote\":\"每季度付款\",\"contractEnd\":\"2026-12-01\"}";
 var response=mvc.perform(post("/api/projects").header("Authorization","Bearer "+token).contentType("application/json").content(body)).andExpect(jsonPath("$.data.paymentNote").value("每季度付款")).andReturn();
 long id=json.readTree(response.getResponse().getContentAsString()).path("data").path("id").asLong();
 mvc.perform(get("/api/projects/"+id).header("Authorization","Bearer "+token)).andExpect(jsonPath("$.data.note").value("续约中")).andExpect(jsonPath("$.data.paymentNote").value("每季度付款"));
 mvc.perform(put("/api/projects/"+id).header("Authorization","Bearer "+token).contentType("application/json").content(body.replace("每季度付款",""))).andExpect(jsonPath("$.data.paymentNote").value("")).andExpect(jsonPath("$.data.note").value("续约中"));
 for(String date:new String[]{"2026-12-31","2027-01-01"}){var p=new FireProject();p.setProjectName(date);p.contractEnd=java.time.LocalDate.parse(date);projects.saveAndFlush(p);}
 var undated=new FireProject();undated.setProjectName("未填日期");projects.saveAndFlush(undated);
 mvc.perform(get("/api/projects/page").param("renewalStart","2026-12-01").param("renewalEnd","2026-12-31").header("Authorization","Bearer "+token)).andExpect(jsonPath("$.data.total").value(2));
 mvc.perform(get("/api/projects").param("renewalStart","2026-12-31").header("Authorization","Bearer "+token)).andExpect(jsonPath("$.data.length()").value(2));
 for(String[] dates:new String[][]{{"2026-12-31","2026-12-01"},{"invalid","2026-12-31"},{"2026-02-30","2026-12-31"}})mvc.perform(get("/api/projects/page").param("renewalStart",dates[0]).param("renewalEnd",dates[1]).header("Authorization","Bearer "+token)).andExpect(jsonPath("$.code").value(400));
 }
 @Test void auditRecordsAreSharedIncludingAdminAndRequireLogin() throws Exception {
 var project=new FireProject();project.setProjectName("共享记录测试");project=projects.saveAndFlush(project);
 mvc.perform(delete("/api/projects/"+project.getId()).header("Authorization","Bearer "+token)).andExpect(jsonPath("$.code").value(200));
 var viewer=new User("auditViewer","x","USER");users.saveAndFlush(viewer);
 var viewerToken=jwt.generateToken("auditViewer","USER",0);
 mvc.perform(get("/api/audit-logs").header("Authorization","Bearer "+viewerToken)).andExpect(status().isOk()).andExpect(jsonPath("$.data.items[0].actor").value("admin")).andExpect(jsonPath("$.data.items[0].action").value("删除"));
 mvc.perform(get("/api/audit-logs")).andExpect(status().isUnauthorized());
 mvc.perform(post("/api/audit-logs").header("Authorization","Bearer "+viewerToken).contentType("application/json").content("{}" )).andExpect(status().isMethodNotAllowed());
 }
 @Test void adminCanChangeAssignedAdministratorRoleButBuiltinAdminIsProtected()throws Exception{
 var privileged=new AccessRole();privileged.name="系统管理员测试";privileged.protectedRole=true;privileged.permissions=com.example.gabackend.service.AccessService.ALL;privileged=roles.saveAndFlush(privileged);
 var ordinary=new AccessRole();ordinary.name="普通测试";ordinary.permissions=Set.of("projects.view");ordinary=roles.saveAndFlush(ordinary);
 var u=new User("assignedAdmin","x","ADMIN");u.roleId=privileged.id;u=users.saveAndFlush(u);
 mvc.perform(get("/api/accounts/"+u.getId()).header("Authorization","Bearer "+token)).andExpect(jsonPath("$.data.protected").value(false));
 String body=json.writeValueAsString(Map.of("login","assignedAdmin","name","普通用户","role",ordinary.id,"enabled",true));
 mvc.perform(put("/api/accounts/"+u.getId()).header("Authorization","Bearer "+token).contentType("application/json").content(body)).andExpect(jsonPath("$.code").value(200));
 assertEquals(ordinary.id,users.findById(u.getId()).orElseThrow().roleId);
 mvc.perform(put("/api/accounts/"+admin.getId()).header("Authorization","Bearer "+token).contentType("application/json").content(body.replace("assignedAdmin","admin"))).andExpect(jsonPath("$.code").value(400));
 }
 @Test void noTokenAndTamperedTokenRejected()throws Exception{mvc.perform(get("/api/projects")).andExpect(status().isUnauthorized());mvc.perform(get("/api/projects").header("Authorization","Bearer "+token+"bad")).andExpect(status().isUnauthorized());}
 @Test void permissionIsCheckedOnEveryRequest()throws Exception{var role=new AccessRole();role.name="只读";role.permissions=Set.of("projects.view");role=roles.saveAndFlush(role);var u=new User("reader","x","VIEWER");u.roleId=role.id;u=users.saveAndFlush(u);String t=jwt.generateToken("reader","VIEWER",0);mvc.perform(get("/api/projects").header("Authorization","Bearer "+t)).andExpect(status().isOk());mvc.perform(post("/api/projects").header("Authorization","Bearer "+t).contentType("application/json").content("{\"name\":\"不能新建\"}")).andExpect(status().isForbidden());u.enabled=false;users.saveAndFlush(u);mvc.perform(get("/api/projects").header("Authorization","Bearer "+t)).andExpect(status().isUnauthorized());}
 @Test void legacyLoginHashesPasswordAndLogoutRevokesToken()throws Exception{var result=mvc.perform(post("/api/auth/login").contentType("application/json").content("{\"username\":\"admin\",\"password\":\"legacy-password\"}")).andExpect(jsonPath("$.code").value(200)).andReturn();assertTrue(users.findById(admin.getId()).orElseThrow().getPassword().startsWith("$2"));String t=json.readTree(result.getResponse().getContentAsString()).path("data").path("token").asText();mvc.perform(post("/api/auth/logout").header("Authorization","Bearer "+t)).andExpect(jsonPath("$.code").value(200));mvc.perform(get("/api/user/info").header("Authorization","Bearer "+t)).andExpect(status().isUnauthorized());}
 @Test void linkedProjectDeletionProtection()throws Exception{var p=new FireProject();p.setProjectName("统一名称");p.company="港安";p=projects.saveAndFlush(p);var b=new Receivable();b.name="统一名称";b.projectId=p.getId();bills.saveAndFlush(b);mvc.perform(delete("/api/projects/"+p.getId()).header("Authorization","Bearer "+token)).andExpect(jsonPath("$.code").value(409));}
 @Test void directoryRenameSynchronizesAndCannotDeleteReferenced()throws Exception{var p=new FireProject();p.setProjectName("测试");p.setPropertyUnit("旧物业");projects.saveAndFlush(p);var result=mvc.perform(post("/api/master-data").header("Authorization","Bearer "+token).contentType("application/json").content("{\"type\":\"property\",\"name\":\"旧物业\"}")).andExpect(jsonPath("$.code").value(200)).andReturn();long id=json.readTree(result.getResponse().getContentAsString()).path("data").path("id").asLong();mvc.perform(put("/api/master-data/"+id).header("Authorization","Bearer "+token).contentType("application/json").content("{\"type\":\"property\",\"name\":\"新物业\"}")).andExpect(jsonPath("$.code").value(200));assertEquals("新物业",projects.findById(p.getId()).orElseThrow().getPropertyUnit());mvc.perform(delete("/api/master-data/"+id).header("Authorization","Bearer "+token)).andExpect(jsonPath("$.code").value(409));}
 @Test void permissionsNormalizeAndReferencedRoleCannotDelete()throws Exception{var result=mvc.perform(post("/api/roles").header("Authorization","Bearer "+token).contentType("application/json").content("{\"name\":\"编辑\",\"permissions\":[\"projects.edit\"]}")).andExpect(jsonPath("$.code").value(200)).andReturn();long id=json.readTree(result.getResponse().getContentAsString()).path("data").path("id").asLong();assertTrue(roles.findById(id).orElseThrow().permissions.contains("projects.view"));var u=new User("editor","x","editor");u.roleId=id;users.saveAndFlush(u);mvc.perform(delete("/api/roles/"+id).header("Authorization","Bearer "+token)).andExpect(jsonPath("$.code").value(409));}

 @Test void personnelValidationAndRename()throws Exception{mvc.perform(post("/api/personnel").header("Authorization","Bearer "+token).contentType("application/json").content("{\"name\":\"张三\",\"role\":\"组长\",\"phone\":\"bad\"}")).andExpect(jsonPath("$.code").value(400));mvc.perform(post("/api/personnel").header("Authorization","Bearer "+token).contentType("application/json").content("{\"name\":\"张三\",\"role\":\"组长\",\"phone\":\"13800000000\"}")).andExpect(jsonPath("$.code").value(200));mvc.perform(post("/api/personnel").header("Authorization","Bearer "+token).contentType("application/json").content("{\"name\":\"张三\",\"role\":\"组员\"}")).andExpect(jsonPath("$.code").value(409));}
 @Test void accountPasswordNeverReturnedAndCaseInsensitiveDuplicate()throws Exception{var r=new AccessRole();r.name="普通";r=roles.saveAndFlush(r);String body=json.writeValueAsString(Map.of("login","NewUser","name","新用户","role",r.id,"password","password123","enabled",true));mvc.perform(post("/api/accounts").header("Authorization","Bearer "+token).contentType("application/json").content(body)).andExpect(jsonPath("$.code").value(200)).andExpect(jsonPath("$.data.password").doesNotExist());mvc.perform(post("/api/accounts").header("Authorization","Bearer "+token).contentType("application/json").content(body.replace("NewUser","newuser"))).andExpect(jsonPath("$.code").value(409));assertTrue(users.findByUsername("NewUser").orElseThrow().getPassword().startsWith("$2"));}
 @Test void xlsxPreservesQuotesAndStoresFormulaPrefixAsText() throws Exception {
 var bill=new Receivable();bill.name="=公式";bill.note="含\"引号";bills.saveAndFlush(bill);
 var response=mvc.perform(get("/api/bills/export").param("fields","name","note").header("Authorization","Bearer "+token))
   .andExpect(status().isOk()).andExpect(content().contentType("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"))
   .andReturn().getResponse().getContentAsByteArray();
 try(var workbook=new org.apache.poi.xssf.usermodel.XSSFWorkbook(new java.io.ByteArrayInputStream(response))) {
  var sheet=workbook.getSheetAt(0);assertEquals(2,sheet.getLastRowNum());
  assertTrue(sheet.getRow(2).getCell(0).getStringCellValue().startsWith("合计："));
  var name=sheet.getRow(1).getCell(0);
  assertEquals(org.apache.poi.ss.usermodel.CellType.STRING,name.getCellType());
  assertEquals("=公式",name.getStringCellValue());
  assertEquals("含\"引号",sheet.getRow(1).getCell(1).getStringCellValue());
 }
 }


 @Test void regionMaintenanceSynchronizesProjectAndProtectsDeletion() throws Exception {
 var p=new FireProject();p.setProjectName("地区测试");p.setRegion("泉州永春");p=projects.saveAndFlush(p);
 var result=mvc.perform(post("/api/master-data").header("Authorization","Bearer "+token).contentType("application/json").content("{\"type\":\"region\",\"name\":\"泉州永春\"}")).andExpect(jsonPath("$.code").value(200)).andReturn();
 long id=json.readTree(result.getResponse().getContentAsString()).path("data").path("id").asLong();
 mvc.perform(put("/api/master-data/"+id).header("Authorization","Bearer "+token).contentType("application/json").content("{\"type\":\"region\",\"name\":\"永春县\"}")).andExpect(jsonPath("$.code").value(200));
 assertEquals("永春县",projects.findById(p.getId()).orElseThrow().getRegion());
 mvc.perform(delete("/api/master-data/"+id).header("Authorization","Bearer "+token)).andExpect(jsonPath("$.code").value(409));
 }

 @Test void quickEditMultipleOwners() throws Exception {
 var p=new FireProject();p.setProjectName("快捷编辑");p=projects.saveAndFlush(p);
 var b=new Receivable();b.name="快捷编辑";b.projectId=p.getId();b.owner="旧负责人";b=bills.saveAndFlush(b);
 mvc.perform(patch("/api/projects/"+p.getId()+"/owner").header("Authorization","Bearer "+token).contentType("application/json").content("{\"owner\":[\"甲\",\"乙\",\"甲\"]}")).andExpect(jsonPath("$.code").value(200)).andExpect(jsonPath("$.data.owner").value("甲、乙"));
 assertEquals("甲、乙",bills.findById(b.id).orElseThrow().owner);
 mvc.perform(patch("/api/bills/"+b.id+"/owner").header("Authorization","Bearer "+token).contentType("application/json").content("{\"owner\":[\"丙\",\"丁\"]}")).andExpect(jsonPath("$.code").value(200)).andExpect(jsonPath("$.data.owner").value("丙、丁"));
 mvc.perform(patch("/api/receivables/"+b.id+"/owner").header("Authorization","Bearer "+token).contentType("application/json").content("{\"owner\":[]}")).andExpect(jsonPath("$.data.owner").value(""));
 mvc.perform(patch("/api/projects/"+p.getId()+"/owner").header("Authorization","Bearer "+token).contentType("application/json").content("{\"owner\":[123]}")).andExpect(jsonPath("$.code").value(400));
 assertEquals("快捷编辑",projects.findById(p.getId()).orElseThrow().getProjectName());
 }

 @Test void ownerFilterIncludesSharedResponsibilitiesAndExport() throws Exception {
 for(String owner:List.of("庄耀铭","庄耀铭（主）王志强","其他人")){var b=new Receivable();b.name="负责人测试";b.owner=owner;bills.saveAndFlush(b);}
 mvc.perform(get("/api/bills").param("owner","庄耀铭").header("Authorization","Bearer "+token)).andExpect(jsonPath("$.data.total").value(2));
 var response=mvc.perform(get("/api/bills/export").param("owner","庄耀铭").param("fields","owner").header("Authorization","Bearer "+token)).andExpect(status().isOk()).andReturn().getResponse().getContentAsByteArray();
 try(var workbook=new org.apache.poi.xssf.usermodel.XSSFWorkbook(new java.io.ByteArrayInputStream(response))) {
  var sheet=workbook.getSheetAt(0);assertEquals(3,sheet.getLastRowNum());
  assertTrue(sheet.getRow(3).getCell(0).getStringCellValue().startsWith("合计："));
  var owners=new HashSet<String>();
  for(int i=1;i<sheet.getLastRowNum();i++) owners.add(sheet.getRow(i).getCell(0).getStringCellValue());
  assertEquals(Set.of("庄耀铭","庄耀铭（主）王志强"),owners);
 }
 }

 @Test void personnelRolesAreFixedAndIndependentOfAccessRoles() throws Exception {
 for(String role:List.of("组长","组员","师傅")){
 var response=mvc.perform(post("/api/personnel").header("Authorization","Bearer "+token).contentType("application/json").content(json.writeValueAsString(Map.of("name","测试"+role,"role",role)))).andExpect(jsonPath("$.code").value(200)).andReturn();
 long id=json.readTree(response.getResponse().getContentAsString()).path("data").path("id").asLong();
 mvc.perform(put("/api/personnel/"+id).header("Authorization","Bearer "+token).contentType("application/json").content(json.writeValueAsString(Map.of("name","测试"+role,"role","系统管理员")))).andExpect(jsonPath("$.code").value(400));
 }
 mvc.perform(post("/api/personnel").header("Authorization","Bearer "+token).contentType("application/json").content(json.writeValueAsString(Map.of("name","无效角色","role","系统管理员")))).andExpect(jsonPath("$.code").value(400));
 }

 @Test void allBillsIncludeUnlinkedRecordsBeyondOneHundred() throws Exception {
 for(int i=0;i<105;i++){var b=new Receivable();b.name="全量测试";bills.save(b);}bills.flush();
 mvc.perform(get("/api/bills").header("Authorization","Bearer "+token)).andExpect(jsonPath("$.data.items.length()").value(105)).andExpect(jsonPath("$.data.total").value(105));
 mvc.perform(get("/api/receivables").param("size","0").header("Authorization","Bearer "+token)).andExpect(jsonPath("$.data.items.length()").value(105));
 mvc.perform(get("/api/bills").param("size","100").param("page","2").header("Authorization","Bearer "+token)).andExpect(jsonPath("$.data.items.length()").value(5)).andExpect(jsonPath("$.data.total").value(105));
 }

 @Test void masterDataCountsAllMatchingProjects() throws Exception {
 String property="深圳市万象美物业管理有限公司泉州分公司";
 var m=new MasterData();m.type="property";m.name=property;m=masters.saveAndFlush(m);
 for(String type:List.of("QUANZHOU","PARTNER")){var p=new FireProject();p.setProjectName(type);p.projectType=type;p.setPropertyUnit(property);projects.saveAndFlush(p);}
 var other=new FireProject();other.setProjectName("其他");other.setPropertyUnit("其他物业");projects.saveAndFlush(other);
 mvc.perform(get("/api/master-data").param("type","property").param("search",property).header("Authorization","Bearer "+token)).andExpect(jsonPath("$.data[0].projectCount").value(2));
 mvc.perform(get("/api/master-data/"+m.id).header("Authorization","Bearer "+token)).andExpect(jsonPath("$.data.projectCount").value(2));
 }

 @Test void initialAdministratorRequiresExplicitPasswordAndDoesNotOverwrite() {
 users.deleteAll();users.flush();
 var init=new com.example.gabackend.service.DirectoryBootstrap(masters,projects,bills,users,roles);
 org.springframework.test.util.ReflectionTestUtils.setField(init,"initialPassword","");init.run();assertEquals(0,users.count());
 org.springframework.test.util.ReflectionTestUtils.setField(init,"initialPassword","a-secure-test-password");init.run();assertEquals(1,users.count());var u=users.findByUsername("admin").orElseThrow();String hash=u.getPassword();assertTrue(new org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder().matches("a-secure-test-password",hash));assertNotNull(u.roleId);
 org.springframework.test.util.ReflectionTestUtils.setField(init,"initialPassword","a-different-test-password");init.run();assertEquals(hash,users.findByUsername("admin").orElseThrow().getPassword());
 }
}
