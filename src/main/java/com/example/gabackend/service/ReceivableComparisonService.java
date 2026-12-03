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
    private record Row(String id,int number,String sheet,Receivable bill,Map<String,Object> values) {}
    private record Session(Instant expires,List<Row> rows,long matched,int skipped,int abnormal,List<Map<String,Object>> differences,List<Map<String,Object>> offline) {}
    private final ReceivableRepository repository;
    private final ObjectMapper mapper;
    private final Map<String,Session> sessions=new HashMap<>();
    private static final Set<String> STATUS=Set.of("已回款","已开票","已开票未回款","未开票","已填开收据","未知");
    private static final Map<String,String> HEADERS=Map.ofEntries(
        Map.entry("时间","start"),Map.entry("起始时间","start"),Map.entry("服务开始时间","start"),Map.entry("回款情况","status"),Map.entry("各组负责人","owner"),Map.entry("扣除挂靠费到账","net"),Map.entry("年度/季度/月度","quarter"),Map.entry("对公或对私","account"),Map.entry("开票时间","invoice"),Map.entry("跟进/回款时间","follow"),Map.entry("其他备注","note"),Map.entry("项目","name"),Map.entry("项目名称","name"),Map.entry("账期","quarter"),Map.entry("状态","status"),Map.entry("回款状态","status"),Map.entry("项目ID","projectId"),Map.entry("公司","company"),Map.entry("物业","property"),Map.entry("负责人","owner"),Map.entry("账户","account"),Map.entry("付款方式","method"),Map.entry("金额","amount"),Map.entry("净额","net"),Map.entry("服务开始日期","start"),Map.entry("服务期起始时间","start"),Map.entry("服务开始","start"),Map.entry("服务结束","end"),Map.entry("开票日期","invoice"),Map.entry("付款到期","due"),Map.entry("跟进时间","follow"),Map.entry("坏账","bad"),Map.entry("备注","note"));
    private static final Set<String> FIELDS=Set.of("name","quarter","status","projectId","company","property","owner","account","method","amount","net","start","end","invoice","due","follow","bad","note");
    public ReceivableComparisonService(ReceivableRepository repository,ObjectMapper mapper) { this.repository=repository;this.mapper=mapper; }
    private static Key key(Receivable b) { return new Key(b.name,b.start); }
    private static LocalDate parseDate(String text, boolean period) {
        String normalized = text.strip();
        if (period) {
            var matcher = java.util.regex.Pattern.compile("(?<![0-9])([0-9]{4})[./-]([0-9]{1,2})[./-]([0-9]{1,2})(?![0-9])").matcher(normalized);
            if (!matcher.find()) throw new IllegalArgumentException("Invalid period");
            return LocalDate.of(Integer.parseInt(matcher.group(1)), Integer.parseInt(matcher.group(2)), Integer.parseInt(matcher.group(3)));
        }
        if (normalized.matches("[0-9]{8}")) return LocalDate.parse(normalized, java.time.format.DateTimeFormatter.BASIC_ISO_DATE);
        normalized = normalized.replace('.', '-').replace('/', '-');
        return LocalDate.parse(normalized, java.time.format.DateTimeFormatter.ofPattern("uuuu-M-d").withResolverStyle(java.time.format.ResolverStyle.STRICT));
    }
    private Failure invalid(List<Error> errors) { return new Failure("IMPORT_VALIDATION_FAILED",400,errors); }
    public synchronized Map<String,Object> create(MultipartFile file) {
        sessions.entrySet().removeIf(e->e.getValue().expires.isBefore(Instant.now()));
        if(sessions.size()>=100) throw new Failure("COMPARISON_CAPACITY_EXCEEDED",429,List.of());
        var rows=new ArrayList<Row>();var seen=new HashMap<Key,String>();int count=0;int abnormal=0;
        try(var in=file.getInputStream();var book=WorkbookFactory.create(in)) {
            var formatter=new DataFormatter(Locale.ROOT);var evaluator=book.getCreationHelper().createFormulaEvaluator();
            for(Sheet sheet:book) {
                if(sheet.getPhysicalNumberOfRows()==0) continue;
                var header=sheet.getRow(sheet.getFirstRowNum());var columns=new LinkedHashMap<Integer,String>();String sn=sheet.getSheetName();
                // Locate the actual header after optional title or explanation rows.
                for (var candidate : sheet) {
                    var detected = new LinkedHashMap<Integer,String>();
                    for (Cell cell : candidate) {
                        String text = formatter.formatCellValue(cell, evaluator).strip();
                        String field = HEADERS.getOrDefault(text, text);
                        if (FIELDS.contains(field) && !detected.containsValue(field))
                            detected.put(cell.getColumnIndex(), field);
                    }
                    if (candidate == header) columns.putAll(detected);
                    if (detected.containsValue("name") && detected.containsValue("start")) {
                        header = candidate;
                        columns = detected;
                        break;
                    }
                }
                for(int i=header.getRowNum()+1;i<=sheet.getLastRowNum();i++) {
                    var row=sheet.getRow(i);if(row==null) continue;boolean blank=true;for(Cell cell:row) if(!formatter.formatCellValue(cell,evaluator).isBlank()){blank=false;break;}if(blank)continue;
                    if(++count>20000) throw invalid(List.of(new Error(i+1,"file","最多支持 20000 行",sn)));
                    var values=new LinkedHashMap<String,Object>();var raw=new LinkedHashMap<String,Object>();
                    for(var col:columns.entrySet()) {
                        String field=col.getValue();Cell cell=row.getCell(col.getKey());String value=formatter.formatCellValue(cell,evaluator).strip();raw.put(field,value.isEmpty()?null:value);if(value.isEmpty())continue;
                        try {
                            Object parsed=value;
                            if(Set.of("start","end","invoice","due","follow").contains(field)) parsed=cell.getCellType()==CellType.NUMERIC&&DateUtil.isCellDateFormatted(cell)?cell.getLocalDateTimeCellValue().toLocalDate():parseDate(value,HEADERS.getOrDefault(formatter.formatCellValue(header.getCell(col.getKey())).strip(),"").equals("start") && formatter.formatCellValue(header.getCell(col.getKey())).strip().equals("时间"));
                            if(Set.of("amount","net").contains(field)) { var money=new BigDecimal(value);if(money.signum()<0||money.scale()>2||money.precision()-money.scale()>16)throw new IllegalArgumentException();parsed=money; }
                            if(field.equals("projectId")) { long id=Long.parseLong(value);if(id<=0)throw new IllegalArgumentException();parsed=id; }
                            if(field.equals("bad")) { if(!Set.of("true","false").contains(value))throw new IllegalArgumentException();parsed=Boolean.valueOf(value); }
                            values.put(field,parsed);raw.put(field,parsed);
                        } catch(RuntimeException e) { /* Preserve malformed values for difference output. */ }
                    }
                    if(!values.containsKey("name")||!values.containsKey("start")){abnormal++;continue;}
                    var k=new Key((String)values.get("name"),(LocalDate)values.get("start"));
                    if(seen.putIfAbsent(k,sn+" 第 "+(i+1)+" 行")!=null){abnormal++;continue;}
                    rows.add(new Row(UUID.randomUUID().toString(),i+1,sn,mapper.convertValue(values,Receivable.class),raw));
                }
            }
        } catch(Failure e){throw e;} catch(Exception e){throw invalid(List.of(new Error(0,"file","无法解析 Excel 文件", "")));}
        Session s=calculate(rows,Instant.now().plusSeconds(7200),abnormal);String id=UUID.randomUUID().toString();sessions.put(id,s);return summary(id,s);
    }
    private Map<String,Object> fields(Receivable bill) { var values=mapper.convertValue(bill,new TypeReference<LinkedHashMap<String,Object>>(){});values.remove("id");values.remove("sourceKey");values.remove("sourceRaw");return values; }
    private Map<String,Object> offline(Row row) { var values=new LinkedHashMap<>(row.values);values.put("importRowId",row.id);values.put("rowNumber",row.number);values.put("sheetName",row.sheet);return values; }
    private Session calculate(List<Row> rows,Instant expires,int abnormal) {
        int skipped=abnormal;var online=new HashMap<Key,List<Receivable>>();for(var b:repository.findAll())online.computeIfAbsent(key(b),k->new ArrayList<>()).add(b);
        var differences=new ArrayList<Map<String,Object>>();var offline=new ArrayList<Map<String,Object>>();var conflicts=new ArrayList<Error>();long matched=0;
        for(var row:rows) {
            var candidates=online.getOrDefault(key(row.bill),List.of());
            if(candidates.size()>1){abnormal++;continue;}
            if(candidates.isEmpty()){offline.add(offline(row));continue;}
            matched++;
            var bill = candidates.get(0);
            // Once name and service start match, only payment status determines equality.
            if (!Objects.equals(bill.status, row.bill.status)) {
                var values = fields(bill);
                values.put("billId", bill.id);
                values.put("importRowId", row.id);
                values.put("rowNumber", row.number);
                values.put("offlineStatus", row.bill.status);
                values.put("offlineValues", row.values);
                values.put("differentFields", List.of("status"));
                differences.add(values);
            }
        }
        if(!conflicts.isEmpty())throw new Failure("ONLINE_MATCH_CONFLICT",409,conflicts);
        return new Session(expires,List.copyOf(rows),matched,skipped,abnormal,differences,offline);
    }
    @org.springframework.transaction.annotation.Transactional
    public synchronized Map<String,Object> sync(String id, List<String> importRowIds) {
        var s = session(id);
        if (importRowIds == null || importRowIds.isEmpty() || importRowIds.size() > 100
                || importRowIds.stream().anyMatch(Objects::isNull)
                || new HashSet<>(importRowIds).size() != importRowIds.size())
            throw new Failure("INVALID_SYNC_REQUEST",400,List.of());
        // Resolve against the displayed comparison snapshot, never a shifting page number.
        var selected = new ArrayList<Map<String,Object>>();
        for (String rowId : importRowIds) {
            var diff = s.differences.stream().filter(d -> rowId.equals(d.get("importRowId"))).findFirst();
            if (diff.isEmpty()) throw new Failure("INVALID_SYNC_ROW",400,List.of());
            selected.add(diff.get());
        }
        selected.sort(Comparator.comparingLong(d -> ((Number)d.get("billId")).longValue()));
        var results = new ArrayList<Map<String,Object>>();
        int synced = 0;
        for (var diff : selected) {
            String rowId = (String)diff.get("importRowId");
            var row = s.rows.stream().filter(r -> r.id.equals(rowId)).findFirst().orElseThrow();
            var bill = repository.findById(((Number)diff.get("billId")).longValue()).orElse(null);
            String reason = null;
            if (bill == null || !key(bill).equals(key(row.bill))) reason = "线上数据已删除或匹配键已变更，请重新比对";
            else if (row.bill.status == null || !STATUS.contains(row.bill.status)
                    || row.bill.amount == null
                    || (row.values.get("invoice") != null && row.bill.invoice == null))
                reason = "线下回款状态、付款金额或开票时间无效，未同步该行";
            else if (!Objects.equals(bill.status, diff.get("status"))
                    && !Objects.equals(bill.status, row.bill.status))
                reason = "线上回款状态已变更，请刷新比对";
            if (reason != null) {
                results.add(Map.of("importRowId",rowId,"success",false,"reason",reason));
                continue;
            }
            bill.status = row.bill.status;
            bill.amount = row.bill.amount;
            // An absent column is not an instruction to erase an existing invoice date.
            if (row.values.containsKey("invoice")) bill.invoice = row.bill.invoice;
            repository.save(bill);
            synced++;
            results.add(Map.of("importRowId",rowId,"billId",bill.id,"success",true));
        }
        repository.flush();
        return Map.of("syncedCount",synced,"failedCount",results.size()-synced,"results",results);
    }
    private Session session(String id){var s=sessions.get(id);if(s==null||s.expires.isBefore(Instant.now())){sessions.remove(id);throw new Failure("COMPARISON_EXPIRED",410,List.of());}return s;}
    private Map<String,Object> summary(String id,Session s){return Map.of("abnormalCount",s.abnormal,"comparisonId",id,"matchedCount",s.matched,"sameCount",s.matched-s.differences.size(),"statusDiffCount",s.differences.size(),"offlineOnlyCount",s.offline.size());}
    public synchronized Map<String,Object> refresh(String id){var old=session(id);var updated=calculate(old.rows,old.expires,old.skipped);sessions.put(id,updated);return summary(id,updated);}
    private Map<String,Object> paginate(List<?> items,int page,int size){if(page<1||size<1||size>100)throw new Failure("INVALID_PAGINATION",400,List.of());return Map.of("items",items.stream().skip((long)(page-1)*size).limit(size).toList(),"total",items.size(),"page",page,"pageSize",size);}
    public synchronized Map<String,Object> page(String id,boolean differences,int page,int size){var s=session(id);return paginate(differences?s.differences:s.offline,page,size);}
    public synchronized Map<String,Object> sameName(String id,String name,int page,int size){session(id);if(name.isBlank())throw new Failure("INVALID_NAME",400,List.of());var items=repository.findAll().stream().filter(b->name.equals(b.name)).sorted(Comparator.comparing(b->b.id)).map(b->{var v=fields(b);v.put("billId",b.id);return v;}).toList();return paginate(items,page,size);}
}
