package com.example.gabackend.service;

import com.example.gabackend.model.FireProject;
import com.example.gabackend.repository.FireProjectRepository;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.apache.poi.ss.usermodel.*;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;
import java.util.*;
import java.time.Instant;

@Service
public class ProjectComparisonService {
    private final FireProjectRepository repository;
    private final ObjectMapper mapper;
    private final Map<String, Session> sessions = new HashMap<>();
    public record ImportRow(String importRowId, int rowNumber, String sheetName, FireProject project) {}
    public record ValidationError(String sheetName, int rowNumber, String field, String reason) {}
    public static class InvalidImport extends IllegalArgumentException {
        public final List<ValidationError> errors;
        public InvalidImport(List<ValidationError> errors) { super("导入校验失败"); this.errors = errors; }
    }
    private record Session(Instant expires, List<ImportRow> rows, List<FireProject> online, List<ImportRow> offline, long same) {}
    private static final Map<String,String> HEADERS = Map.ofEntries(
        Map.entry("合同编号","contractNo"), Map.entry("项目编号","contractNo"), Map.entry("项目名称","projectName"),
        Map.entry("物业单位","propertyUnit"), Map.entry("负责人","maintenanceLeader"), Map.entry("维保负责人","maintenanceLeader"),
        Map.entry("联系人","contactPerson"), Map.entry("联系电话","contactPhone"), Map.entry("区域","region"),
        Map.entry("公司","company"), Map.entry("项目分类","category"), Map.entry("合同金额","contractAmount"),
        Map.entry("面积","area"), Map.entry("合同开始日期","contractStart"), Map.entry("合同结束日期","contractEnd"),
        Map.entry("备注","note"));
    private static final Set<String> FIELDS = Set.of("contractNo","projectName","propertyUnit","maintenanceLeader","contactPerson","contactPhone","region","company","category","projectType","contractAmount","area","contractStart","contractEnd","note","paymentNote","contact","settlement","renewalOwner","followStatus","contractStatus","followDate","bankProject","posted","contractUploaded","fireHostModel","platformPractitioner","contractTerm");
    public ProjectComparisonService(FireProjectRepository repository, ObjectMapper mapper) { this.repository=repository; this.mapper=mapper; }
    public static String number(String value) { return value==null?"":value.strip(); }
    public synchronized Map<String,Object> create(MultipartFile file) {
        sessions.entrySet().removeIf(e -> e.getValue().expires.isBefore(Instant.now()));
        if(sessions.size()>=100) throw new IllegalArgumentException("比对任务过多，请稍后重试");
        var rows=new ArrayList<ImportRow>(); var errors=new ArrayList<ValidationError>(); var seen=new HashMap<String,String>();
        try(var in=file.getInputStream(); var book=WorkbookFactory.create(in)) {
            var format=new DataFormatter(Locale.ROOT); var evaluator=book.getCreationHelper().createFormulaEvaluator();
            for(Sheet sheet:book) {
                if(sheet.getPhysicalNumberOfRows()==0) continue;
                Row header=sheet.getRow(sheet.getFirstRowNum()); var columns=new LinkedHashMap<Integer,String>();
                for(Cell cell:header) { String name=format.formatCellValue(cell).strip(); String field=HEADERS.getOrDefault(name,name); if(FIELDS.contains(field)) { if(columns.containsValue(field)) errors.add(new ValidationError(sheet.getSheetName(),header.getRowNum()+1,field,"重复表头")); columns.put(cell.getColumnIndex(),field); } }
                if(!columns.containsValue("contractNo")) { errors.add(new ValidationError(sheet.getSheetName(),header.getRowNum()+1,"contractNo","缺少合同编号表头")); continue; }
                for(int i=header.getRowNum()+1;i<=sheet.getLastRowNum();i++) {
                    Row row=sheet.getRow(i); if(row==null) continue;
                    boolean blank=true; for(Cell cell:row) if(!format.formatCellValue(cell,evaluator).isBlank()) { blank=false; break; } if(blank) continue;
                    var values=new LinkedHashMap<String,Object>();
                    for(var col:columns.entrySet()) { Cell cell=row.getCell(col.getKey()); String value=format.formatCellValue(cell,evaluator).strip();
                        if(!value.isEmpty()) { if(cell!=null && cell.getCellType()==CellType.NUMERIC && DateUtil.isCellDateFormatted(cell) && Set.of("contractStart","contractEnd","followDate").contains(col.getValue())) value=cell.getLocalDateTimeCellValue().toLocalDate().toString(); values.put(col.getValue(),value); }
                    }
                    String no=number((String)values.get("contractNo")); String location=sheet.getSheetName()+" 第 "+(i+1)+" 行";
                    if(no.isEmpty()) errors.add(new ValidationError(sheet.getSheetName(),i+1,"contractNo","项目编号不能为空"));
                    else { String prior=seen.putIfAbsent(no,location); if(prior!=null) errors.add(new ValidationError(sheet.getSheetName(),i+1,"contractNo","项目编号重复，与 "+prior+" 重复")); }
                    try { FireProject project=mapper.convertValue(values,FireProject.class); project.contractNo=no; rows.add(new ImportRow(UUID.randomUUID().toString(),i+1,sheet.getSheetName(),project)); }
                    catch(IllegalArgumentException e) { errors.add(new ValidationError(sheet.getSheetName(),i+1,"project","字段格式无效，请检查金额、日期或布尔值")); }
                    if(rows.size()+errors.size()>20000) throw new IllegalArgumentException("导入最多支持 20000 行");
                }
            }
        } catch(java.io.IOException e) { throw new IllegalArgumentException("无法读取 Excel 文件",e); }
        if(!errors.isEmpty()) throw new InvalidImport(errors);
        if(rows.isEmpty()) throw new IllegalArgumentException("文件中没有项目数据");
        String id=UUID.randomUUID().toString(); sessions.put(id,calculate(rows,Instant.now().plusSeconds(7200))); return summary(id);
    }
    private Session calculate(List<ImportRow> rows, Instant expires) {
        var all=repository.findAll(); var onlineNumbers=new HashSet<String>(); all.forEach(p->{if(!number(p.contractNo).isEmpty()) onlineNumbers.add(number(p.contractNo));});
        var offlineNumbers=new HashSet<String>(); rows.forEach(r->offlineNumbers.add(r.project.contractNo));
        return new Session(expires,List.copyOf(rows),all.stream().filter(p->!offlineNumbers.contains(number(p.contractNo))).sorted(Comparator.comparing(FireProject::getId)).toList(),rows.stream().filter(r->!onlineNumbers.contains(r.project.contractNo)).toList(),offlineNumbers.stream().filter(onlineNumbers::contains).count());
    }
    private Session session(String id) { Session s=sessions.get(id); if(s==null||s.expires.isBefore(Instant.now())) { sessions.remove(id); throw new NoSuchElementException("比对结果不存在或已过期，请重新导入"); } return s; }
    public synchronized Map<String,Object> summary(String id) { var s=session(id); return Map.of("comparisonId",id,"sameCount",s.same,"onlineOnlyCount",s.online.size(),"offlineOnlyCount",s.offline.size(),"expiresAt",s.expires); }
    public synchronized Map<String,Object> refresh(String id) { var s=session(id); sessions.put(id,calculate(s.rows,s.expires)); return summary(id); }
    public synchronized Map<String,Object> page(String id, boolean online, int page, int size) {
        if(page<1||size<1||size>100) throw new IllegalArgumentException("分页参数无效"); var s=session(id); List<?> items=online?s.online:s.offline;
        return Map.of("items",items.stream().skip((long)(page-1)*size).limit(size).toList(),"total",items.size(),"page",page,"pageSize",size);
    }
}
