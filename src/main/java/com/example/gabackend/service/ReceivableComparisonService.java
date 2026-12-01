package com.example.gabackend.service;

import com.example.gabackend.model.Receivable;
import com.example.gabackend.repository.ReceivableRepository;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.apache.poi.ss.usermodel.*;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;
import java.time.*;
import java.math.BigDecimal;
import java.util.*;

@Service
public class ReceivableComparisonService {
    public record Error(int rowNumber, String field, String reason, String sheetName) {}
    public static class Failure extends RuntimeException {
        public final String code; public final List<Error> errors; public final int httpStatus;
        public Failure(String code, int status, List<Error> errors) { super(code); this.code=code; this.httpStatus=status; this.errors=errors; }
    }
    private record Key(String name,LocalDate start) {}
    private record Row(String id,int number,String sheet,Receivable bill) {}
    private record Session(Instant expires,List<Row> rows,long matched,List<Map<String,Object>> differences,List<Map<String,Object>> offline) {}
    private final ReceivableRepository repository;
    private final ObjectMapper mapper;
    private final Map<String,Session> sessions=new HashMap<>();
    private static final Set<String> STATUS=Set.of("已回款","已开票","已开票未回款","未开票","已填开收据","未知");
    private static final Map<String,String> HEADERS=Map.ofEntries(
        Map.entry("项目","name"),Map.entry("项目名称","name"),Map.entry("账期","quarter"),Map.entry("状态","status"),Map.entry("回款状态","status"),Map.entry("项目ID","projectId"),Map.entry("公司","company"),Map.entry("物业","property"),Map.entry("负责人","owner"),Map.entry("账户","account"),Map.entry("付款方式","method"),Map.entry("金额","amount"),Map.entry("净额","net"),Map.entry("服务开始日期","start"),Map.entry("服务期起始时间","start"),Map.entry("服务开始","start"),Map.entry("服务结束","end"),Map.entry("开票日期","invoice"),Map.entry("付款到期","due"),Map.entry("跟进时间","follow"),Map.entry("坏账","bad"),Map.entry("备注","note"));
    private static final Set<String> FIELDS=Set.of("name","quarter","status","projectId","company","property","owner","account","method","amount","net","start","end","invoice","due","follow","bad","note");
    public ReceivableComparisonService(ReceivableRepository repository,ObjectMapper mapper) { this.repository=repository;this.mapper=mapper; }
    private static Key key(Receivable b) { return new Key(b.name,b.start); }
    private Failure invalid(List<Error> errors) { return new Failure("IMPORT_VALIDATION_FAILED",400,errors); }
    public synchronized Map<String,Object> create(MultipartFile file) {
        sessions.entrySet().removeIf(e->e.getValue().expires.isBefore(Instant.now()));
        if(sessions.size()>=100) throw new Failure("COMPARISON_CAPACITY_EXCEEDED",429,List.of());
        var rows=new ArrayList<Row>();var errors=new ArrayList<Error>();var seen=new HashMap<Key,String>();int count=0;
        try(var in=file.getInputStream();var book=WorkbookFactory.create(in)) {
            var formatter=new DataFormatter(Locale.ROOT);var evaluator=book.getCreationHelper().createFormulaEvaluator();
            for(Sheet sheet:book) {
                if(sheet.getPhysicalNumberOfRows()==0) continue;
                var header=sheet.getRow(sheet.getFirstRowNum());var columns=new LinkedHashMap<Integer,String>();String sn=sheet.getSheetName();
                for(Cell cell:header) { String text=formatter.formatCellValue(cell).strip();String field=HEADERS.getOrDefault(text,text);if(FIELDS.contains(field)) { if(columns.containsValue(field)) errors.add(new Error(header.getRowNum()+1,field,"重复表头",sn)); columns.put(cell.getColumnIndex(),field); } }
                for(String field:List.of("name","start","status","amount")) if(!columns.containsValue(field)) errors.add(new Error(header.getRowNum()+1,field,"缺少必填列",sn));
                for(int i=header.getRowNum()+1;i<=sheet.getLastRowNum();i++) {
                    var row=sheet.getRow(i);if(row==null) continue;boolean blank=true;for(Cell cell:row) if(!formatter.formatCellValue(cell,evaluator).isBlank()){blank=false;break;}if(blank)continue;
                    if(++count>20000) throw invalid(List.of(new Error(i+1,"file","最多支持 20000 行",sn)));
                    var values=new LinkedHashMap<String,Object>();int before=errors.size();
                    for(var col:columns.entrySet()) {
                        String field=col.getValue();Cell cell=row.getCell(col.getKey());String value=formatter.formatCellValue(cell,evaluator).strip();if(value.isEmpty())continue;
                        try {
                            Object parsed=value;
                            if(Set.of("start","end","invoice","due","follow").contains(field)) parsed=cell.getCellType()==CellType.NUMERIC&&DateUtil.isCellDateFormatted(cell)?cell.getLocalDateTimeCellValue().toLocalDate():LocalDate.parse(value);
                            if(Set.of("amount","net").contains(field)) { var money=new BigDecimal(value);if(money.signum()<0||money.scale()>2||money.precision()-money.scale()>16)throw new IllegalArgumentException();parsed=money; }
                            if(field.equals("projectId")) { long id=Long.parseLong(value);if(id<=0)throw new IllegalArgumentException();parsed=id; }
                            if(field.equals("bad")) { if(!Set.of("true","false").contains(value))throw new IllegalArgumentException();parsed=Boolean.valueOf(value); }
                            values.put(field,parsed);
                        } catch(RuntimeException e) {errors.add(new Error(i+1,field,"字段格式或取值无效",sn));}
                    }
                    for(String field:List.of("name","start","status","amount")) if(!values.containsKey(field))errors.add(new Error(i+1,field,"必填字段不能为空或格式无效",sn));
                    if(values.containsKey("status")&&!STATUS.contains(values.get("status"))) errors.add(new Error(i+1,"status","回款状态无效",sn));
                    if(values.get("start") instanceof LocalDate start && values.get("end") instanceof LocalDate end && start.isAfter(end))errors.add(new Error(i+1,"end","服务结束日期不能早于开始日期",sn));
                    var k=new Key((String)values.get("name"),(LocalDate)values.get("start"));String prior=seen.putIfAbsent(k,sn+" 第 "+(i+1)+" 行");if(prior!=null)errors.add(new Error(i+1,"name,start","匹配键重复，与 "+prior+" 重复",sn));
                    if(errors.size()==before)rows.add(new Row(UUID.randomUUID().toString(),i+1,sn,mapper.convertValue(values,Receivable.class)));
                }
            }
        } catch(Failure e){throw e;} catch(Exception e){throw invalid(List.of(new Error(0,"file","无法解析 Excel 文件", "")));}
        if(!errors.isEmpty())throw invalid(errors);
        if(rows.isEmpty())throw invalid(List.of(new Error(0,"file","文件中没有账期数据","")));
        Session s=calculate(rows,Instant.now().plusSeconds(7200));String id=UUID.randomUUID().toString();sessions.put(id,s);return summary(id,s);
    }
    private Map<String,Object> fields(Receivable bill) { var values=mapper.convertValue(bill,new TypeReference<LinkedHashMap<String,Object>>(){});values.remove("id");values.remove("sourceKey");values.remove("sourceRaw");return values; }
    private Map<String,Object> offline(Row row) { var values=fields(row.bill);values.put("importRowId",row.id);values.put("rowNumber",row.number);values.put("sheetName",row.sheet);return values; }
    private Session calculate(List<Row> rows,Instant expires) {
        var online=new HashMap<Key,List<Receivable>>();for(var b:repository.findAll())online.computeIfAbsent(key(b),k->new ArrayList<>()).add(b);
        var differences=new ArrayList<Map<String,Object>>();var offline=new ArrayList<Map<String,Object>>();var conflicts=new ArrayList<Error>();long matched=0;
        for(var row:rows) {
            var candidates=online.getOrDefault(key(row.bill),List.of());
            if(candidates.size()>1){conflicts.add(new Error(row.number,"name,start","线上存在多个相同匹配键，账期 ID: "+candidates.stream().map(b->b.id).toList(),row.sheet));continue;}
            if(candidates.isEmpty()){offline.add(offline(row));continue;}
            matched++;var bill=candidates.get(0);if(!Objects.equals(bill.status,row.bill.status)){var values=fields(bill);values.put("billId",bill.id);values.put("importRowId",row.id);values.put("rowNumber",row.number);values.put("offlineStatus",row.bill.status);differences.add(values);}
        }
        if(!conflicts.isEmpty())throw new Failure("ONLINE_MATCH_CONFLICT",409,conflicts);
        return new Session(expires,List.copyOf(rows),matched,differences,offline);
    }
    private Session session(String id){var s=sessions.get(id);if(s==null||s.expires.isBefore(Instant.now())){sessions.remove(id);throw new Failure("COMPARISON_EXPIRED",410,List.of());}return s;}
    private Map<String,Object> summary(String id,Session s){return Map.of("comparisonId",id,"matchedCount",s.matched,"sameCount",s.matched-s.differences.size(),"statusDiffCount",s.differences.size(),"offlineOnlyCount",s.offline.size());}
    public synchronized Map<String,Object> refresh(String id){var old=session(id);var updated=calculate(old.rows,old.expires);sessions.put(id,updated);return summary(id,updated);}
    private Map<String,Object> paginate(List<?> items,int page,int size){if(page<1||size<1||size>100)throw new Failure("INVALID_PAGINATION",400,List.of());return Map.of("items",items.stream().skip((long)(page-1)*size).limit(size).toList(),"total",items.size(),"page",page,"pageSize",size);}
    public synchronized Map<String,Object> page(String id,boolean differences,int page,int size){var s=session(id);return paginate(differences?s.differences:s.offline,page,size);}
    public synchronized Map<String,Object> sameName(String id,String name,int page,int size){session(id);if(name.isBlank())throw new Failure("INVALID_NAME",400,List.of());var items=repository.findAll().stream().filter(b->name.equals(b.name)).sorted(Comparator.comparing(b->b.id)).map(b->{var v=fields(b);v.put("billId",b.id);return v;}).toList();return paginate(items,page,size);}
}
