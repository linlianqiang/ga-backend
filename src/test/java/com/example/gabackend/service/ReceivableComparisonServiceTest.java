package com.example.gabackend.service;
import com.example.gabackend.model.Receivable;
import com.example.gabackend.repository.ReceivableRepository;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockMultipartFile;
import java.io.ByteArrayOutputStream;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
class ReceivableComparisonServiceTest {
    MockMultipartFile file(String... starts)throws Exception{
        try(var book=new XSSFWorkbook();var out=new ByteArrayOutputStream()){
            var s=book.createSheet();var h=s.createRow(0);String[] headers={"项目名称","服务开始","状态","金额"};for(int i=0;i<4;i++)h.createCell(i).setCellValue(headers[i]);
            for(int i=0;i<starts.length;i++){var r=s.createRow(i+1);r.createCell(0).setCellValue("项目A");r.createCell(1).setCellValue(starts[i]);r.createCell(2).setCellValue("已回款");r.createCell(3).setCellValue("100.00");}
            book.write(out);return new MockMultipartFile("file",out.toByteArray());
        }
    }
    Receivable bill(long id,String start){var b=new Receivable();b.id=id;b.name="项目A";b.start=java.time.LocalDate.parse(start);b.quarter="线上账期";b.status="未开票";return b;}
    @Test void matchesCompositeKeyAndRefreshIsAtomic()throws Exception{
        var repo=mock(ReceivableRepository.class);var service=new ReceivableComparisonService(repo,new ObjectMapper().findAndRegisterModules());
        when(repo.findAll()).thenReturn(List.of(bill(1,"2026-01-01"),bill(2,"2026-07-01")));
        var result=service.create(file("2026-01-01","2026-04-01"));String id=(String)result.get("comparisonId");
        assertEquals(1L,result.get("matchedCount"));assertEquals(1,result.get("statusDiffCount"));assertEquals(1,result.get("offlineOnlyCount"));
        var items=(List<?>)service.page(id,true,1,20).get("items");var diff=(Map<?,?>)items.get(0);assertEquals("未开票",diff.get("status"));assertEquals("已回款",diff.get("offlineStatus"));
        assertEquals(2,service.sameName(id,"项目A",1,20).get("total"));assertEquals(0,service.sameName(id,"项目",1,20).get("total"));
        when(repo.findAll()).thenReturn(List.of(bill(1,"2026-01-01"),bill(3,"2026-01-01")));
        assertEquals("ONLINE_MATCH_CONFLICT",assertThrows(ReceivableComparisonService.Failure.class,()->service.refresh(id)).code);
        assertEquals(1,service.page(id,true,1,20).get("total"));
        when(repo.findAll()).thenReturn(List.of());assertEquals(2,service.refresh(id).get("offlineOnlyCount"));verify(repo,never()).save(any());
    }
    @Test void sameStatusIsSameDataRegardlessOfQuarter()throws Exception{
        var repo=mock(ReceivableRepository.class);var service=new ReceivableComparisonService(repo,new ObjectMapper().findAndRegisterModules());
        var online=bill(1,"2026-01-01");online.status="已回款";online.quarter="无需匹配此字段";
        when(repo.findAll()).thenReturn(List.of(online));
        var result=service.create(file("2026-01-01","2026-04-01"));
        assertEquals(1L,result.get("sameCount"));assertEquals(0,result.get("statusDiffCount"));assertEquals(1,result.get("offlineOnlyCount"));
        online.name="另一个项目";
        assertEquals(2,service.refresh((String)result.get("comparisonId")).get("offlineOnlyCount"));
    }
    @Test void validatesAndExpires()throws Exception{
        var service=new ReceivableComparisonService(mock(ReceivableRepository.class),new ObjectMapper().findAndRegisterModules());
        var error=assertThrows(ReceivableComparisonService.Failure.class,()->service.create(file("2026-01-01","2026-01-01","")));
        assertEquals("IMPORT_VALIDATION_FAILED",error.code);assertTrue(error.errors.stream().anyMatch(e->e.rowNumber()==3&&e.reason().contains("重复")));assertTrue(error.errors.stream().anyMatch(e->e.rowNumber()==4&&e.field().equals("start")));
        assertEquals(410,assertThrows(ReceivableComparisonService.Failure.class,()->service.refresh("missing")).httpStatus);
    }
}
