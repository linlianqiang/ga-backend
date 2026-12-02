# 回款 Excel 导入比对 API

前缀 `/api/receivable-import/comparisons`，沿用现有登录鉴权。创建、刷新需要 `ledger.edit`，查询比对结果需要 `ledger.view`。导入及比对不写账期数据。

| 方法 | 路径 | 参数 |
|---|---|---|
| POST | 空路径或 `/` | multipart 文件字段 `file` |
| GET | `/{comparisonId}/status-differences` | page、pageSize |
| GET | `/{comparisonId}/offline-only` | page、pageSize |
| GET | `/{comparisonId}/same-name` | name、page、pageSize |
| POST | `/{comparisonId}/refresh` | 无 |

成功沿用 `{code:200,message,data}`；导入及刷新 data 为 `{comparisonId,matchedCount,sameCount,statusDiffCount,offlineOnlyCount}`。matchedCount 为名称与服务开始日期匹配的数量，包含状态不同的匹配项；sameCount 为匹配且回款状态一致的相同数据数量，等于 matchedCount - statusDiffCount。分页 data 为 `{items,total,page,pageSize}`，默认 1/20，pageSize 最大 100。

按 name + start（服务开始日期） 两字段精确匹配线上全量数据。导入文本去除首尾空格；同名搜索 name 精确匹配，不限账期。状态差异返回线上字段及 billId、importRowId、rowNumber、offlineStatus；仅线下返回平铺的线下字段及 importRowId、rowNumber、sheetName；同名搜索返回线上字段及 billId。字段包括 name、quarter、start、end、status、invoice、amount 及现有账期表单字段。

Excel 支持 xls/xlsx；每个非空工作表第一行为表头，空白行跳过，行号包含表头。支持字段名及现有回款导出中文表头，额外支持项目名称、回款状态、服务开始日期、服务期起始时间。必填 name、start、status、amount；quarter 可选且不参与匹配。日期为 YYYY-MM-DD 或 Excel 日期单元格；金额非负、最多两位小数及16位整数；bad 为 true/false。状态支持：已回款、已开票、已开票未回款、未开票、已填开收据、未知。文件内匹配键跨工作表去重。最多20000行。projectId 可导入，缺失时新增弹窗仍需选择关联项目，沿用 POST /api/bills 校验。

校验失败 HTTP 400：`{code:"IMPORT_VALIDATION_FAILED",errors:[{rowNumber,field,reason,sheetName}]}`。线上存在多个相同导入匹配键时 HTTP 409、code=ONLINE_MATCH_CONFLICT，errors 列出行号和冲突账期 ID。失效或不存在的比对 HTTP 410、code=COMPARISON_EXPIRED。分页参数范围错误 HTTP 400、code=INVALID_PAGINATION。

编辑调用 GET/PUT /api/bills/{billId}，新增调用 POST /api/bills。保存成功后 refresh，再加载两个分页列表；失败保留表单；刷新失败只重试刷新。修改名称或账期后依最终线上值重算，原始导入行保留。新导入或刷新失败不会替换已有结果。

任务保存在单实例内存，两小时后过期，重启失效；最多100个有效任务，多实例部署需会话粘滞或共享存储。刷新不延长有效期。同名搜索实时读取线上数据，分页差异列表读取最近一次成功比对的快照。
