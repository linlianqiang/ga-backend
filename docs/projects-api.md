> 后续补充了公司/备注、项目账期关联及删除保护，详见 [完整业务接口](business-api.md)。以下是初版字段与导入记录。

# 项目管理 API

沿用 JWT Bearer Token 和 `{code,message,data}`。业务错误 code=400/404。现有 HTTP 响应习惯不变。

| 方法 | 地址 | 说明 |
|---|---|---|
| GET | /api/projects | 兼容旧接口，data 是完整数组；支持筛选 |
| GET | /api/projects/page | 分页及筛选汇总 |
| GET | /api/projects/{id} | 详情 |
| POST | /api/projects | 新增 |
| PUT | /api/projects/{id} | 全量修改 |
| DELETE | /api/projects/{id} | 删除 |

类型 projectType：QUANZHOU 泉州（含银行）、XIAMEN 厦门、PARTNER 合作伙伴、TERMINATED 合同终止。bankProject 区分银行。category 兼容前端的 总公司/厦门分公司/合作挂靠项目/合同终止，分别映射以上类型。建议写入只传 projectType 或 category 之一。

筛选参数：name（或 projectName）、contractNo、owner、property、region、contact、settlement 为模糊匹配；projectType、category、bankProject、warning 为精确匹配。areaMin/areaMax、contractAmountMin/contractAmountMax 为范围；termStart/termEnd 按合同期限交集查询。日期 YYYY-MM-DD。warning：正常、30天内到期、已到期、未填写、已终止，按上海当前日期计算。

分页 page 从1开始，size 默认10、最大100。data 包含 items/total/page/size/summary；summary 包含 projectCount、contractAmount、expiringThisMonth，汇总整个筛选集而非当前页。

创建/修改示例：
```json
{"name":"示例项目","projectType":"QUANZHOU","bankProject":false,"contractNo":"GAXF-WB-202611001","owner":"负责人","property":"物业公司","region":"泉州","contact":"联系人 13800000000","area":10000.50,"contractAmount":25000,"settlement":"每季度","contractStart":"2026-11-01","contractEnd":"2027-10-31","posted":true}
```
name 必填，projectType 默认 QUANZHOU；金额/面积非负且至多2位小数，合同开始日期不能晚于结束日期。PUT 未传的普通字段清空。name/projectName、owner/maintenanceLeader、property/propertyUnit 兼容。原 projectNumber/contactPerson/contactPhone/fireHostModel/platformPractitioner/contractTerm 保留。contractNo 是合同编号，不等于原表序号；同一合同可能对应多个项目，不对合同号去重。

附加字段：renewalOwner 续约跟进人、followDate 跟进日期、followStatus 跟进情况、contractStatus 原合同状态；posted/contractUploaded 布尔未知为null，postedRaw/contractUploadedRaw 保留原文。上传标记仅代表原表状态，不代表后端已有附件，本次不含合同文件上传接口。

sourceKey/sourceSheet/sourceRow/sourceRaw 是导入溯源信息，API 新建时清除、修改时保留。sharedAmountGroup/sharedAmountRaw 记录跨项目合并金额，金额仅计入首行以防重复汇总，不能理解为该行项目独享金额。尚未按项目名称自动关联回款台账，避免同名项目错配；删除项目不删除回款台账。

## 清洗与导入

```sh
python3 scripts/clean_projects.py '<Excel路径>'
mvn spring-boot:run -Dspring-boot.run.arguments="--projects.import-file=data/projects.json"
```
输出 data/projects.json 与 data/projects-import-report.json。仅处理前四表：合同执行中177、银行25、厦门18、合作伙伴84，共304条。泉州类别合计202条。61项清洗问题记录（含共享金额非首行不重复计入），保留原始数据。混合文字数值、未知日期不推断，结构化值留空；只按明确的合并单元格扩展非金额字段。原表到期提醒是缓存值，不入库，API动态计算。

可明确解析且去除合并重复后的合同金额合计为11199680.59元，不代表所有合同的完整总额。原文件不改动。

导入使用事务和 SHA256+工作表序号+行号唯一键，相同文件重复执行不新增，不覆盖旧项目。修改文件后的新批次需要人工核对，不能作为自动更新使用。正常启动不带 projects.import-file 参数。已完成授权入库，并通过独立数据库连接核对：304条，泉州202（银行25）、厦门18、合作伙伴84；可解析合同金额合计11199680.59元。

项目列表及分页按合同截止日升序排列（即剩余天数升序），已到期项目在前，未填写截止日的项目在最后；同日按 ID 降序。返回只读字段 remainingDays：合同截止日减去上海时区今天的自然日天数，今天到期为 0，已到期为负数，无截止日为 null。

## 手动终止合同（前端请求规则）

到期只产生 warning=已到期、remainingDays 为负数，不自动改变 projectType，不自动移入合同终止列表。只有明确的人工操作才终止合同，前端不可根据剩余天数推断终止。

1. 点击“终止合同”弹出确认框；取消不发送请求。
2. 确认后调用 POST /api/projects/{id}/terminate，无请求体，携带 Authorization: Bearer <token>。需要 projects.edit 权限。提交中禁用确认按钮。
3. 检查响应体 code（不能只看 HTTP 状态）：200 成功，data 为更新后的完整项目，projectType=TERMINATED、category=合同终止、warning=已终止；404 项目不存在。认证失败 HTTP 401，权限不足 HTTP 403。
4. 成功后关闭弹窗并重新请求原分类列表及汇总；合同终止列表使用 GET /api/projects/page?projectType=TERMINATED&page=1&size=10。原分类继续传 QUANZHOU/XIAMEN/PARTNER，项目自动不再匹配原分类。无 projectType 筛选的列表仍包含所有分类。
5. 失败展示 message，不提前从列表移除项目；重复终止同一项目返回成功，不重复变更。当前页移除后为空时回退一页重新查询。

此接口仅修改 projectType，保留项目 ID、所属公司、合同日期、金额及关联账期，不删除项目或账期。remainingDays 仍按截止日计算，不因终止而清零。普通 PUT 是全量修改，前端编辑已终止项目时必须保留返回的 projectType，不能用旧数据覆盖。

## 到期续约筛选

GET /api/projects 和 GET /api/projects/page 均支持可选参数 renewalMonths：

| 选项 | 参数值 |
|---|---|
| 近一个月 | 1 |
| 近两个月 | 2 |
| 近三个月 | 3 |

不传或空字符串表示不限；其他值返回业务 code=400。以上海时区今天加 N 个自然月为截止上限（包含当天），不设下限，不是固定 30/60/90 天。所有已过期项目和今天到期的项目也纳入筛选。近两个月包含近一个月，近三个月包含近两个月。排除已终止、未填写截止日的项目；不会自动修改项目分类。按剩余天数升序排列：负数、0、正数，已过期越久越靠前。

示例：GET /api/projects/page?projectType=QUANZHOU&renewalMonths=1&page=1&size=10。
与其他筛选条件取交集，先筛选再排序、分页，total 和 summary 同步按筛选结果计算。前端切换或清空选项后重置 page=1；清空时删除 renewalMonths 参数。

## 项目名称多选

列表和分页接口支持重复查询参数 projectNames，多个名称精确匹配，任意一个匹配即可。同名项目都会返回；重复选项不产生重复数据。与其他筛选条件取交集，并在排序、分页和汇总之前生效。

示例：GET /api/projects/page?projectNames=甲项目&projectNames=乙项目&page=1&size=10

前端使用 URLSearchParams.append('projectNames', name) 逐项追加并自动 URL 编码，不要用逗号拼接，也不要使用 projectNames[]。名称中的逗号按名称本身处理。清空多选时不传此参数（空白值也忽略），选择变化重置 page=1。旧 name/projectName 参数仍为模糊查询，与多选同时传时取交集。

## 新增项目并生成应收账期

已实现两个 POST 接口，均要求 JWT 及 projects.edit、ledger.edit 权限。生成的是应收账期，不是实际到账 Receipt；默认“未开票”。前端“生成回款记录”默认勾选，未勾选仍调用原 POST /api/projects。

### 预览（不入库）

POST /api/projects/receivables-preview

```json
{
  "project": {
    "name": "示例项目",
    "projectType": "QUANZHOU",
    "contractStart": "2027-01-01",
    "contractEnd": "2027-12-31",
    "contractAmount": 120000,
    "settlement": "季度付款"
  },
  "paymentCycleMonths": 3
}
```

沿用 {code,message,data}，data 包含 paymentCycleMonths、count、totalAmount、receivables。每条 receivables 包含 quarter、start、end、amount、due（默认 null）。前端弹窗展示日期和金额，允许修改 amount、due；日期与期次由后端生成。

周期允许 1/3/6/12（月/季/半年/年）。标准结算文本可自动推导；无法识别时必须显式指定 paymentCycleMonths。显式指定 paymentCycleMonths 时优先使用该周期生成账期，不要求与项目结算方式一致；未传时才从结算方式推导。以合同起始日锚定自然月边界，结束日包含在服务范围内，末期截断到合同截止日。月底边界始终从原起始日计算，避免日期逐期漂移；最多1200条。

contractAmount 按整个合同总额处理。按各期合同月数分摊，完整月权重为1，不完整月按该锚定月实际服务天数/整月天数折算；累计金额四舍五入到分再求各期差额，确保合计等于合同总额且金额非负。全年完整合同季度付款通常生成4条，每条总额的1/4。due 不根据服务结束日自动猜测，按约定填写或保持 null。

### 确认联合保存

POST /api/projects/with-receivables

提交与预览相同的 project、paymentCycleMonths，增加 requestId（UUID）和完整的 receivables 数组（预览的全部行，带用户修改的 amount/due）。不需要预先创建项目或填写 projectId。

成功 data 包含 project、receivables、count；每条账期的 projectId 指向新项目。后端固定状态“未开票”，复制项目名称、公司、物业、负责人，忽略客户端的账期 ID、状态及关联字段。日期必须逐条与生成规则一致，金额非负且最多两位小数，合计必须等于合同总额。

项目、全部账期、幂等请求记录在同一事务提交；任意数据库写入失败全部回滚。新增表 project_creation_request 存储 UUID、请求指纹及成功响应，由当前 ddl-auto=update 建表。生产若禁用自动建表，部署前须按实体建立该表。

相同 requestId 和相同内容重试，返回首次成功响应，不重复生成；同一 requestId 改变内容返回409。并发相同请求由数据库主键约束保护，竞争请求可能返回409，原请求完成后可用相同内容和 requestId 重试。失败回滚不占用 requestId。前端同一次确认和网络重试复用 UUID，用户修改内容后使用新 UUID。

错误：HTTP 400 参数、日期、金额或周期无效；401未登录；403缺少任一权限；409项目重名或请求冲突；非预期保存失败返回5xx，事务回滚。前端同时检查 HTTP 状态及响应 code，不把失败当成保存成功。

### 前端交互

1. 勾选生成时，保存按钮仅调用预览，打开待确认弹窗。
2. 取消弹窗不保存任何数据，保留项目表单。
3. 确认时调用联合保存，禁用重复点击，成功后关闭弹窗并刷新项目/回款列表。
4. 修改合同日期、总额、结算方式或付款周期后重新预览。
5. 未勾选时沿用普通项目保存接口。
