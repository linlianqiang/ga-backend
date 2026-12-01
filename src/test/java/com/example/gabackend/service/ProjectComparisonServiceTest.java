package com.example.gabackend.service;
import com.example.gabackend.model.FireProject;
import com.example.gabackend.repository.FireProjectRepository;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockMultipartFile;
import java.io.ByteArrayOutputStream;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
class ProjectComparisonServiceTest {
    private MockMultipartFile file(String... numbers) throws Exception {
        try(var w=new XSSFWorkbook();var out=new ByteArrayOutputStream()) {
            var s=w.createSheet("项目");var h=s.createRow(0);h.createCell(0).setCellValue("合同编号");h.createCell(1).setCellValue("项目名称");
            for(int i=0;i<numbers.length;i++){var r=s.createRow(i+1);r.createCell(0).setCellValue(numbers[i]);r.createCell(1).setCellValue("线下名称");}
            w.write(out);return new MockMultipartFile("file","projects.xlsx","application/octet-stream",out.toByteArray());
        }
    }
    @Test void comparesOnlyNumbersAndRefreshesWithoutWriting() throws Exception {
        var repo=mock(FireProjectRepository.class);var p=new FireProject();p.setId(1L);p.contractNo="001";p.setProjectName("不同名称");
        when(repo.findAll()).thenReturn(List.of(p));var service=new ProjectComparisonService(repo,new ObjectMapper());
        var result=service.create(file(" 001 ","002"));String id=(String)result.get("comparisonId");
        assertEquals(1L,result.get("sameCount"));assertEquals(1,result.get("offlineOnlyCount"));assertEquals(0,result.get("onlineOnlyCount"));
        assertEquals(1,((List<?>)service.page(id,false,1,1).get("items")).size());
        when(repo.findAll()).thenReturn(List.of());assertEquals(2,service.refresh(id).get("offlineOnlyCount"));
        verify(repo,never()).save(any());verify(repo,never()).deleteById(any());
        assertThrows(IllegalArgumentException.class,()->service.page(id,false,0,20));
    }
    @Test void reportsBlankAndDuplicateRows() throws Exception {
        var service=new ProjectComparisonService(mock(FireProjectRepository.class),new ObjectMapper());
        var e=assertThrows(ProjectComparisonService.InvalidImport.class,()->service.create(file("001"," 001 ","")));
        assertEquals(List.of(3,4),e.errors.stream().map(ProjectComparisonService.ValidationError::rowNumber).toList());
    }
}
