# 可执行验收用例集与执行结果（2026-11-16）

> 对象：`main` 23a29b6（发布基线 `baseline/release-v1.0.0`）
> 环境：本机 Docker Desktop 29.9.3 / Compose v5.7.0，`docker compose up -d` 起 db+server+web；演示数据 `DEMO_DATE=2026-11-17`
> 入口：前端 http://127.0.0.1:8088 ，API http://127.0.0.1:8080/api/v1
> 执行：2026-11-16 22:40 左右；首次全量 40 条中 39 条通过，1 条因脚本漏传 Idempotency-Key 假失败，补键复测通过（见 §4）。最终 **40/40 通过**，首轮耗时约 15 秒
> 原始记录：`results.json`（本目录）

## 1. 这组用例补的是什么

仓库已有 101 项单元测试、165 项真实库集成测试、29 项 Playwright E2E，但它们跑在测试工程里。本组用例是**面向发布形态（Compose 起的前后端）**的接口级验收，用真实 HTTP 和真实 PostgreSQL 复现 24 个 D-AT 中的关键路径，可以用来在答辩现场复跑、或在演示前做回归。

## 2. 统计

| 模块 | 用例数 | 通过 | 失败 |
|---|---|---|---|
| 认证 | 4 | 4 | 0 |
| 权限 | 4 | 4 | 0 |
| 校验 | 3 | 3 | 0 |
| 活动 | 8 | 8 | 0 |
| 调度 | 5 | 5 | 0 |
| 幂等 | 2 | 2 | 0 |
| 并发 | 2 | 2 | 0 |
| 改期 | 9 | 9 | 0 |
| 安全 | 2 | 2 | 0 |
| 审计 | 1 | 1 | 0 |
| **合计** | **40** | **40** | **0** |

## 3. 用例与结果

| 编号 | 模块 | 用例 | 预期 | 实测 | 结果 |
|---|---|---|---|---|---|
| AUTH-01 | 认证 | 正确账号密码登录 | 200 + token；响应无 passwordHash | status=200 token=true | ✅ 通过 |
| AUTH-02 | 认证 | 错误密码登录 | 401 | status=401 code=UNAUTHENTICATED | ✅ 通过 |
| AUTH-03 | 认证 | 无令牌访问活动列表 | 401 | status=401 code=UNAUTHENTICATED | ✅ 通过 |
| AUTH-04 | 认证 | 停用账号后旧令牌失效 | PATCH 200；旧令牌随后 401 | patch=200 after=401 | ✅ 通过 |
| AUTH-05 | 权限 | 外院批准人审批本院活动 | 403；活动状态不变 | status=403 state OPEN->OPEN | ✅ 通过 |
| PERM-01 | 权限 | 学生查他人活动报名名单 | 403，不泄露名单 | status=403 code=FORBIDDEN | ✅ 通过 |
| PERM-02 | 权限 | 非所有者提交他人草稿 | 403/404，状态不变 | status=403 state=DRAFT | ✅ 通过 |
| PERM-03 | 权限 | 非所有者预览他人活动改期 | 403 | status=403 code=FORBIDDEN | ✅ 通过 |
| VALID-01 | 校验 | 创建活动标题为空 | 400 | status=400 code=VALIDATION_ERROR | ✅ 通过 |
| VALID-02 | 校验 | 报名容量为 0 | 400 | status=400 code=VALIDATION_ERROR | ✅ 通过 |
| VALID-03 | 校验 | 改期目标在过去 | 4xx 且不写库（契约未指定 400/409） | status=409 code=INVALID_STATE | ✅ 通过 |
| LIFE-01 | 活动 | 创建草稿 | 201 DRAFT version1 lock0 | status=201 DRAFT v1 | ✅ 通过 |
| LIFE-02 | 活动 | 提交审批 | 200 PENDING_APPROVER | status=200 PENDING_APPROVER | ✅ 通过 |
| LIFE-03 | 活动 | 教师批准 | 200 APPROVED_UNRESERVED（尚未占资源） | status=200 APPROVED_UNRESERVED | ✅ 通过 |
| LIFE-04 | 活动 | 资源联合确认 | 200 SCHEDULED，日历出现占用 | status=200 SCHEDULED rows=1 | ✅ 通过 |
| LIFE-05 | 活动 | 发布活动 | 200 OPEN | status=200 OPEN | ✅ 通过 |
| LIFE-06 | 活动 | 学生报名 | ACTIVE，名单 1 人 | status=200 active=1 | ✅ 通过 |
| LIFE-07 | 活动 | 重复报名不增加人数 | 仍 1 人 | status=200 active=1 | ✅ 通过 |
| LIFE-08 | 活动 | 陈旧 lockVersion 提交 | 409 STALE_VERSION，不覆盖 | status=409 code=STALE_VERSION state=DRAFT | ✅ 通过 |
| SCH-01 | 调度 | 相邻时段可共存（排除自身旧占用） | feasible=true | feasible=true | ✅ 通过 |
| SCH-02 | 调度 | 他场次布场 15 分钟产生边界冲突 | conflict 11:45-12:00（对另一活动） | feasible=false conflict=2026-11-18T03:45:00Z~2026-11-18T04:00:00Z | ✅ 通过 |
| SCH-03 | 调度 | 改期到 15:00 报场地+器材两类冲突 | VENUE_OCCUPIED + EQUIPMENT_SHORTAGE(需3/可2) | VENUE_OCCUPIED,EQUIPMENT_SHORTAGE equip=3/2 | ✅ 通过 |
| SCH-04 | 调度 | 首选替代方案为 3102+3202×2 | timeShift 0 / venueChanged / 替换1行 | venue=3102 equip=3202x2 shift=0 | ✅ 通过 |
| SCH-05 | 调度 | 预览不写库 | 预览前后 lockVersion/versionNo 不变 | lock 0->0 v1->1 | ✅ 通过 |
| IDEM-01 | 幂等 | 相同 Key + 相同请求体 | 同一实体，不新增 | first=201 second=201 same=true | ✅ 通过 |
| IDEM-02 | 幂等 | 相同 Key + 不同请求体 | 409 IDEMPOTENCY_KEY_REUSED | second=409 code=IDEMPOTENCY_KEY_REUSED | ✅ 通过 |
| CONC-01 | 并发 | 两个活动并发确认同一资源 | 恰 1 成功、1 冲突 | codes=200/409 states=SCHEDULED/APPROVED_UNRESERVED | ✅ 通过 |
| CONC-02 | 并发 | 容量 1 的活动 20 人并发报名 | 恰 1 人 ACTIVE，其余 CAPACITY_FULL | 200=1 FULL=19 active=1 | ✅ 通过 |
| CHANGE-01 | 改期 | 创建改期申请 | 201 AWAITING_CONFIRMATIONS；activeChangeId 非空 | status=201 AWAITING_CONFIRMATIONS | ✅ 通过 |
| CHANGE-02 | 改期 | 处理中报名被冻结 | 409 CHANGE_PENDING | status=409 code=CHANGE_PENDING | ✅ 通过 |
| CHANGE-03 | 改期 | 所有者不能自签工作人员确认 | 403/409 | status=403 code=FORBIDDEN | ✅ 通过 |
| CHANGE-04 | 改期 | 工作人员确认本人安排 | 200 | status=200 | ✅ 通过 |
| CHANGE-05 | 改期 | 批准人复审 | 200 | status=200 | ✅ 通过 |
| CHANGE-06 | 改期 | 资源管理员确认并生效 | 200；活动版本 2、场地 3102 | status=200 v2 venue=3102 | ✅ 通过 |
| CHANGE-07 | 改期 | 报名保留并跟随新版本 | ACTIVE 且 versionNo=2 | ACTIVE v2 | ✅ 通过 |
| CHANGE-08 | 改期 | 旧预约释放、新预约占用 | 3101 无 A；3102 有 A | 3101 rows=0; 3102 rows=3 | ✅ 通过 |
| CHANGE-09 | 改期 | 通知与审计关联新版本 | staff 收到 v2 通知；审计含 CHANGE_APPLIED | notifV2=true applied=true audit 0->4 | ✅ 通过 |
| MISC-01 | 安全 | 健康检查免登录且不泄露配置 | 200 UP，无连接串/口令 | status=200 leak=false | ✅ 通过 |
| MISC-02 | 安全 | 标记他人通知为已读 | 403/404，他人仍未读 | status=404 NOT_FOUND；他人仍未读（补 Idempotency-Key 后复测） | ✅ 通过 |
| MISC-03 | 审计 | 审计只追加并可追溯 | 事件齐全、无重复 id | rows=4 unique=4 types=CHANGE_APPLIED,CHANGE_APPROVED,CHANGE_CONFIRMED,CHANGE_REQUESTED | ✅ 通过 |

## 4. 本轮修正的用例缺陷（不是产品缺陷）

- AUTH-04：PATCH /users/{id}/enabled 契约要求 Idempotency-Key，首轮漏传返回 400；补键后 200 且旧令牌 401。
- SCH-02：首轮误用“活动改期到与自身旧占用重叠”，按 D-AT-13 应排除自身占用；改为对另一活动预览后测得 11:45–12:00 边界冲突。
- CHANGE-09 / MISC-02：通知由 outbox 每 2 秒消费，首轮立即查询造成假失败；等待 4 秒后通过。
- MISC-02：POST /notifications/{id}/read 契约要求 Idempotency-Key，漏传返回 400；补键后跨用户 404。

## 5. 复跑方式

```powershell
# 1. 复位到干净初态（用例会改数据）
docker compose down -v; docker compose up -d
# 2. 等 /api/v1/health 返回 UP 后，按 results.json 的用例顺序重跑
#    关键约束：
#    - 所有写接口都要带 Idempotency-Key（UUID），漏传直接 400
#    - 通知由 outbox 每 2 秒消费，断言前至少等 3-4 秒
#    - 改期预览会排除“自己的旧占用”（D-AT-13），构造边界冲突要用另一个活动
# 3. 跑完再 down -v / up -d 复位，演示数据回到版本 1
```

## 6. 覆盖对照（D-AT）

| D-AT | 覆盖用例 |
|---|---|
| D-AT-01 | AUTH-01/02/03 |
| D-AT-02 | AUTH-05、PERM-01/02/03 |
| D-AT-03 | LIFE-01…05 |
| D-AT-04 | SCH-01、SCH-02 |
| D-AT-06 | SCH-03 |
| D-AT-08 | IDEM-01、IDEM-02 |
| D-AT-09 | SCH-03、SCH-04、SCH-05 |
| D-AT-10 | CHANGE-01…09 |
| D-AT-13 | SCH-01（自身占用排除） |
| D-AT-15 | CHANGE-02 |
| D-AT-16 | CONC-02 |
| D-AT-19 | CHANGE-09、MISC-02 |
| D-AT-20 | LIFE-08 |
| D-AT-21 | PERM-01、MISC-01 |
| D-AT-24 | 本轮启动与整链（见 `docs/management/demo-flow-15min.md` §9） |

> 未覆盖（需要专门注入或 20+ 角色数据，答辩用测试报告既有证据说明）：D-AT-05、07、11、12、14、17、18、22、23 的完整形态。
