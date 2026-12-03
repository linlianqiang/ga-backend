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
        assertEquals(1,service.refresh(id).get("abnormalCount"));
        assertEquals(0,service.page(id,true,1,20).get("total"));
        when(repo.findAll()).thenReturn(List.of());assertEquals(2,service.refresh(id).get("offlineOnlyCount"));verify(repo,never()).save(any());
    }
    @Test void sameStatusIgnoresOtherFieldsAndRefreshDetectsStatusChange()throws Exception{
        var repo=mock(ReceivableRepository.class);var service=new ReceivableComparisonService(repo,new ObjectMapper().findAndRegisterModules());
        var online=bill(1,"2026-01-01");online.amount=new java.math.BigDecimal("999.00");online.status="已回款";online.quarter="无需匹配此字段";
        when(repo.findAll()).thenReturn(List.of(online));
        var result=service.create(file("2026-01-01","2026-04-01"));
        assertEquals(1L,result.get("sameCount"));assertEquals(0,result.get("statusDiffCount"));assertEquals(1,result.get("offlineOnlyCount"));
        String id=(String)result.get("comparisonId");
        assertEquals(0,service.page(id,true,1,20).get("total"));
        online.status="未开票";
        var refreshed=service.refresh(id);
        assertEquals(0L,refreshed.get("sameCount"));
        assertEquals(1,refreshed.get("statusDiffCount"));
        var differences=(List<?>)service.page(id,true,1,20).get("items");
        assertEquals(List.of("status"),((Map<?,?>)differences.get(0)).get("differentFields"));
        online.name="另一个项目";
        assertEquals(2,service.refresh((String)result.get("comparisonId")).get("offlineOnlyCount"));
    }
    @Test void missingColumnsAreCountedAndTitleRowsAreSupported() throws Exception {
        var service = new ReceivableComparisonService(mock(ReceivableRepository.class), new ObjectMapper().findAndRegisterModules());
        try (var book = new XSSFWorkbook(); var out = new ByteArrayOutputStream()) {
            var invalid = book.createSheet("缺少匹配列");
            invalid.createRow(0).createCell(0).setCellValue("备注");
            invalid.createRow(1).createCell(0).setCellValue("异常记录");
            var partial = book.createSheet("缺少起始时间");
            partial.createRow(0).createCell(0).setCellValue("项目名称");
            partial.createRow(1).createCell(0).setCellValue("项目A");
            var valid = book.createSheet("带标题");
            valid.createRow(0).createCell(0).setCellValue("回款参照表");
            var header = valid.createRow(2);
            header.createCell(0).setCellValue("项目名称");
            header.createCell(1).setCellValue("服务开始");
            var row = valid.createRow(3);
            row.createCell(0).setCellValue("项目A");
            row.createCell(1).setCellValue("2026-01-01");
            book.write(out);
            var result = service.create(new MockMultipartFile("file", out.toByteArray()));
            assertEquals(2, result.get("abnormalCount"));
            assertEquals(1, result.get("offlineOnlyCount"));
        }
    }
    @Test void dottedDatesMatchSystemDates() throws Exception {
        var repo=mock(ReceivableRepository.class);
        when(repo.findAll()).thenReturn(List.of(bill(1,"2026-01-01")));
        var service=new ReceivableComparisonService(repo,new ObjectMapper().findAndRegisterModules());
        assertEquals(1L,service.create(file("2026.01.01")).get("matchedCount"));
        assertEquals(1L,service.create(file("2026/1/1")).get("matchedCount"));
        assertEquals(1,service.create(file("2026.02.30")).get("abnormalCount"));
    }
    @Test void syncOnlySubmittedRowsAndRefreshSummary() throws Exception {
        var repo=mock(ReceivableRepository.class);
        var first=bill(1,"2026-01-01");first.amount=new java.math.BigDecimal("9.00");
        var second=bill(2,"2026-04-01");
        when(repo.findAll()).thenReturn(List.of(first,second));
        when(repo.findById(1L)).thenReturn(Optional.of(first));
        var service=new ReceivableComparisonService(repo,new ObjectMapper().findAndRegisterModules());
        var summary=service.create(file("2026-01-01","2026-04-01"));
        String id=(String)summary.get("comparisonId");
        var page=(List<?>)service.page(id,true,1,1).get("items");
        String rowId=(String)((Map<?,?>)page.get(0)).get("importRowId");
        var result=service.sync(id,List.of(rowId));
        assertEquals(1,result.get("syncedCount"));
        assertEquals("已回款",first.status);
        assertEquals(new java.math.BigDecimal("100.00"),first.amount);
        assertEquals("线上账期",first.quarter);
        assertEquals("未开票",second.status);
        verify(repo,never()).save(second);
        assertEquals(1L,service.refresh(id).get("sameCount"));
        assertThrows(ReceivableComparisonService.Failure.class,()->service.sync(id,List.of("unknown")));
    }
    @Test void validatesAndExpires()throws Exception{
        var service=new ReceivableComparisonService(mock(ReceivableRepository.class),new ObjectMapper().findAndRegisterModules());
        var result=service.create(file("2026-01-01","2026-01-01",""));
        assertEquals(2,result.get("abnormalCount"));
        assertEquals(1,result.get("offlineOnlyCount"));
        assertEquals(2,service.refresh((String)result.get("comparisonId")).get("abnormalCount"));
        assertEquals(410,assertThrows(ReceivableComparisonService.Failure.class,()->service.refresh("missing")).httpStatus);
    }
}
