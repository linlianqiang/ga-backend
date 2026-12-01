# 项目 Excel 导入比对

统一响应为 `{code,message,data}`，成功 code=200。合同编号 contractNo 是唯一比对键，区分大小写、去除首尾空格，保留文本前导零。比对不修改项目，不受项目页面筛选或分页影响。

- `POST /api/project-import/comparisons`：multipart 字段 `file`，支持 xls/xlsx。
- `GET /api/project-import/comparisons/{id}`：查询汇总。
- `POST /api/project-import/comparisons/{id}/refresh`：使用保留的导入行与最新线上全量项目重新计算。
- `GET /api/project-import/comparisons/{id}/online-only?page=1&pageSize=20`
- `GET /api/project-import/comparisons/{id}/offline-only?page=1&pageSize=20`

汇总 data：`comparisonId,sameCount,onlineOnlyCount,offlineOnlyCount,expiresAt`。
分页 data：`items,total,page,pageSize`，pageSize 为 1–100。
仅线上 items 为现有 FireProject 对象，线上 ID 字段为 `id`。
仅线下 items 为 `{importRowId,rowNumber,sheetName,project}`，project 可直接预填新增表单。
校验失败 code=400，data.errors 为 `{sheetName,rowNumber,field,reason}[]`；行号为实际 Excel 行号。任务不存在或过期 code=404。

每个非空工作表第一行作为表头，完全空白行跳过；所有工作表统一检查编号重复。支持最多 20000 行。表头支持新增项目字段名（contractNo/projectName 等），以及合同编号、项目编号、项目名称、物业单位、负责人、维保负责人、联系人、联系电话、区域、公司、项目分类、合同金额、面积、合同开始日期、合同结束日期、备注。未知列忽略。日期使用 YYYY-MM-DD 或 Excel 日期单元格，布尔值使用 true/false。编号列建议设为文本，已丢失的前导零不能恢复。

前端新增继续调用 POST /api/projects，删除继续调用 DELETE /api/projects/{id}，删除保留关联账期限制。成功后调用 refresh 并重新加载两个分页列表；新增时改动编号不会消费原始导入行。禁止仅在前端增减数量。新增、编辑补充非空合同编号冲突检查，历史空编号兼容保留。

当前实现为单实例内存任务，最多 100 个任务，有效期两小时，刷新不延长有效期；重启失效，多实例需要会话粘滞或后续替换共享存储。相同数量按唯一编号计数，历史线上重复编号不自动合并；线上空编号归入仅线上列表。编号唯一性目前为应用层检查，尚无数据库唯一索引，并发写入的严格唯一性需要清理历史重复编号后增加数据库约束。
