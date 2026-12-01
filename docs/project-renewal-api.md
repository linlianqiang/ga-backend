# 项目备注与到期续约：前端接入规则

## 字段

| JSON 字段 | 页面名称 | 类型 | 规则 |
| --- | --- | --- | --- |
| paymentNote | 付款信息备注 | string / null | 新增独立字段，数据库 TEXT；历史项目初始为 null |
| note | 续约情况备注 | string / null | 原备注字段，仅改显示名称，历史值不迁移、不清空 |

两个字段适用于项目新增 `POST /api/projects`、编辑 `PUT /api/projects/{id}`、详情 `GET /api/projects/{id}`、列表 `GET /api/projects` 及分页 `GET /api/projects/page`。项目与账期联合创建 `POST /api/projects/with-receivables` 的 `project` 对象也支持这两个字段。

新增或编辑的项目对象示例：

```json
{
  "name": "示例项目",
  "category": "总公司",
  "contractStart": "2026-01-01",
  "contractEnd": "2026-12-31",
  "paymentNote": "按季度付款，收到发票后付款",
  "note": "已联系物业，续约洽谈中"
}
```

编辑接口仍为完整对象更新，不是 PATCH。单元格编辑应先读取详情，再合并修改字段提交，避免遗漏其他字段造成清空。传 `""` 或 `null` 可清空备注；列表显示空值时使用 `—`，表单用空字符串。账期、回款的 `note` 字段含义不变。

## 日历筛选

前端使用日期范围组件，发送日历日期字符串 `YYYY-MM-DD`，不要使用 UTC 时间戳转换。以下两个列表接口共用规则：

```text
GET /api/projects/page?page=1&size=20&renewalStart=2026-12-01&renewalEnd=2026-12-31
GET /api/projects?renewalStart=2026-12-01&renewalEnd=2026-12-31
```

- `renewalStart`：合同截止日期 `contractEnd >= renewalStart`。
- `renewalEnd`：合同截止日期 `contractEnd <= renewalEnd`。
- 两端均包含当天，支持只传一端；清空日历后省略这两个参数。
- 有日期条件时不返回合同截止日期为空的项目；无日期条件时不额外排除这些项目。
- 日期条件与分类、名称等条件取交集，不额外排除合同终止分类。
- 非法日期或开始晚于结束，返回业务 `code: 400`、`message: 筛选参数无效`（沿用现有响应结构，HTTP 状态可能为 200）。
- 旧 `renewalMonths` 参数保留兼容，但不能与新日期范围同时传入；混用返回业务 400。
- `termStart` / `termEnd` 是原合同区间交集筛选，不等同于到期日期范围，请勿替代使用。
- 点击查询时将页码重置为 1。导出应携带相同筛选参数，按已有分页取全量数据后生成文件；两列导出字段分别为 `paymentNote`、`note`。

## 发布

先更新并重启后端，再发布前端。现有 `ddl-auto=update` 会为 `fire_project` 增加 `payment_note` TEXT 列，不需要重命名原 `note` 列。若生产环境改为手动迁移，应先添加该可空列。权限继续沿用 `projects.view` / `projects.edit`，无新增权限码。
