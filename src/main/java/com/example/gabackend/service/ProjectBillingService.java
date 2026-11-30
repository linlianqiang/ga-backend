package com.example.gabackend.service;

import com.example.gabackend.dto.ProjectBillingRequest;
import com.example.gabackend.dto.ProjectBillingRequest.Line;
import com.example.gabackend.model.*;
import com.example.gabackend.repository.*;
import com.fasterxml.jackson.databind.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.dao.DataIntegrityViolationException;
import java.math.*;
import java.time.*;
import java.time.temporal.ChronoUnit;
import java.util.*;
import java.security.MessageDigest;

@Service
public class ProjectBillingService {
    private final FireProjectRepository projects;
    private final ReceivableRepository bills;
    private final ProjectCreationRepository requests;
    private final ProjectLinks links;
    private final ObjectMapper mapper;
    public ProjectBillingService(FireProjectRepository p, ReceivableRepository b, ProjectCreationRepository r,
                                 ProjectLinks l, ObjectMapper m) {
        projects=p; bills=b; requests=r; links=l; mapper=m;
    }
    private void require(boolean condition,String message) {
        if(!condition) throw new IllegalArgumentException(message);
    }
    private boolean money(BigDecimal n) {
        return n!=null&&n.signum()>=0&&n.scale()<=2&&n.precision()-n.scale()<=16;
    }
    public Map<String,Object> preview(ProjectBillingRequest request) {
        var p=request.project();
        require(p!=null,"请填写项目信息");
        require(p.getProjectName()!=null&&!p.getProjectName().isBlank()&&p.getProjectName().length()<=255,"项目名称无效");
        if(p.projectType==null)p.projectType="QUANZHOU";
        require(Set.of("QUANZHOU","XIAMEN","PARTNER").contains(p.projectType),"仅支持生成未终止项目的账期");
        require(money(p.contractAmount)&&(p.area==null||money(p.area)),"合同总额或面积无效");
        require(p.contractStart!=null&&p.contractEnd!=null&&!p.contractEnd.isBefore(p.contractStart)
                &&p.contractEnd.getYear()<9999,"请填写有效合同期限");
        int cycle=cycle(request);
        var lines=new ArrayList<Line>();
        var weights=new ArrayList<BigDecimal>();
        var stop=p.contractEnd.plusDays(1);
        for(int i=0;;i++) {
            var start=p.contractStart.plusMonths((long)i*cycle);
            if(!start.isBefore(stop))break;
            require(i<1200,"账期数量不能超过1200条");
            var next=p.contractStart.plusMonths((long)(i+1)*cycle);
            var end=next.isBefore(stop)?next:stop;
            BigDecimal weight=BigDecimal.ZERO;
            for(int j=i*cycle;j<(i+1)*cycle;j++) {
                var a=p.contractStart.plusMonths(j);
                if(!a.isBefore(end))break;
                var b=p.contractStart.plusMonths(j+1);
                var clipped=b.isBefore(end)?b:end;
                weight=weight.add(BigDecimal.valueOf(ChronoUnit.DAYS.between(a,clipped))
                    .divide(BigDecimal.valueOf(ChronoUnit.DAYS.between(a,b)),16,RoundingMode.HALF_UP));
            }
            weights.add(weight);
            lines.add(new Line("第"+(i+1)+"期",start,end.minusDays(1),null,null));
        }
        var totalWeight=weights.stream().reduce(BigDecimal.ZERO,BigDecimal::add);
        BigDecimal allocated=BigDecimal.ZERO,cumulative=BigDecimal.ZERO;
        for(int i=0;i<lines.size();i++) {
            cumulative=cumulative.add(weights.get(i));
            var target=i==lines.size()-1?p.contractAmount.setScale(2):
                p.contractAmount.multiply(cumulative).divide(totalWeight,2,RoundingMode.HALF_UP);
            var line=lines.get(i);
            lines.set(i,new Line(line.quarter(),line.start(),line.end(),target.subtract(allocated),null));
            allocated=target;
        }
        return Map.of("receivables",lines,"count",lines.size(),"totalAmount",allocated,"paymentCycleMonths",cycle);
    }
    private int cycle(ProjectBillingRequest r) {
        Integer inferred=switch(Objects.toString(r.project().settlement,"").trim()){
            case "月付","月付款","每月","每月付款" -> 1;
            case "季付","季度付","季度付款","每季度","每季度付款" -> 3;
            case "半年付","半年付款","每半年","每半年付款" -> 6;
            case "年付","年付款","年度付款","每年","每年付款" -> 12;
            default -> null;
        };
        Integer value=r.paymentCycleMonths()==null?inferred:r.paymentCycleMonths();
        require(value!=null&&Set.of(1,3,6,12).contains(value),"请选择付款周期：1、3、6或12个月");
        require(inferred==null||inferred.equals(value),"付款周期与结算方式不一致");
        return value;
    }
    private String fingerprint(ProjectBillingRequest r) {
        try {
            var canonical=mapper.copy().configure(SerializationFeature.ORDER_MAP_ENTRIES_BY_KEYS,true);
            var tree=mapper.valueToTree(r);
            ((com.fasterxml.jackson.databind.node.ObjectNode)tree).remove("requestId");
            // Derived date-sensitive fields are not part of a submitted project's identity.
            var project=(com.fasterxml.jackson.databind.node.ObjectNode)tree.get("project");
            project.remove(List.of("warning","remainingDays"));
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(
                canonical.writeValueAsBytes(canonical.convertValue(tree,TreeMap.class))));
        } catch(Exception e) { throw new IllegalArgumentException("请求内容无效",e); }
    }
    @Transactional
    public JsonNode create(ProjectBillingRequest r) {
        require(r.requestId()!=null&&r.requestId().matches("[0-9a-fA-F]{8}(-[0-9a-fA-F]{4}){3}-[0-9a-fA-F]{12}"),"requestId必须为UUID");
        var preview=preview(r);
        var hash=fingerprint(r);
        var existing=requests.findById(r.requestId().toLowerCase(Locale.ROOT));
        if(existing.isPresent()) {
            if(!existing.get().fingerprint.equals(hash))throw new DataIntegrityViolationException("requestId已用于不同请求");
            try{return mapper.reader().with(DeserializationFeature.USE_BIG_DECIMAL_FOR_FLOATS).readTree(existing.get().response);}catch(Exception e){throw new IllegalStateException(e);}
        }
        @SuppressWarnings("unchecked") var expected=(List<Line>)preview.get("receivables");
        require(r.receivables()!=null&&r.receivables().size()==expected.size(),"请确认完整账期列表");
        BigDecimal sum=BigDecimal.ZERO;
        for(int i=0;i<expected.size();i++) {
            var line=r.receivables().get(i);var e=expected.get(i);
            require(line!=null&&e.start().equals(line.start())&&e.end().equals(line.end()),"账期日期须与合同及付款周期一致");
            require(money(line.amount()),"账期金额无效");
            sum=sum.add(line.amount());
        }
        require(sum.compareTo(r.project().contractAmount)==0,"账期金额合计必须等于合同总额");
        var p=r.project();p.setId(null);
        if(links.duplicate(p))throw new DataIntegrityViolationException("同公司下项目名称已存在");
        var key=new ProjectCreation();key.id=r.requestId().toLowerCase(Locale.ROOT);key.fingerprint=hash;
        requests.saveAndFlush(key); // Unique key serializes concurrent retries; failure rolls back all writes.
        p.sourceKey=null;p.sourceRaw=null;p.sourceSheet=null;p.sourceRow=null;p.sharedAmountGroup=null;p.sharedAmountRaw=null;
        projects.saveAndFlush(p);
        var saved=new ArrayList<Receivable>();
        for(int i=0;i<expected.size();i++) {
            var line=r.receivables().get(i);var b=new Receivable();
            b.projectId=p.getId();b.name=p.getProjectName();b.company=p.company;b.property=p.getPropertyUnit();b.owner=p.getMaintenanceLeader();
            b.quarter=expected.get(i).quarter();b.start=line.start();b.end=line.end();b.amount=line.amount();b.due=line.due();
            b.status="未开票";b.bad=false;b.method=p.settlement;
            saved.add(bills.saveAndFlush(b));
        }
        var result=mapper.valueToTree(Map.of("project",p,"receivables",saved,"count",saved.size()));
        key.response=result.toString();requests.saveAndFlush(key);
        return result;
    }
}
