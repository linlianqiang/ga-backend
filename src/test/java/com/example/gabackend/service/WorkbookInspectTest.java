package com.example.gabackend.service;
import org.junit.jupiter.api.Test;
import com.example.gabackend.repository.ReceivableRepository;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.mock.web.MockMultipartFile;
import static org.mockito.Mockito.*;
import static org.junit.jupiter.api.Assertions.*;
class WorkbookInspectTest {
@Test void inspect() throws Exception {
var path=System.getProperty("comparison.sample");
org.junit.jupiter.api.Assumptions.assumeTrue(path!=null);
try(var in=java.nio.file.Files.newInputStream(java.nio.file.Path.of(path))) {
var service=new ReceivableComparisonService(mock(ReceivableRepository.class),new ObjectMapper().findAndRegisterModules());
var result=service.create(new MockMultipartFile("file",in));
System.out.println("SAMPLE RESULT "+result);
assertTrue((Integer)result.get("offlineOnlyCount")>0);
}}
}