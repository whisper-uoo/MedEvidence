# MedEvidence V1.0

基于大语言模型的医学文献智能检索与证据综述系统。面向医学科研学习者，支持从研究问题出发检索真实 PubMed 文献、筛选候选、核对摘要并生成带 PMID 引用的 AI 综述。适用于医学人工智能导论课程展示和本地科研学习。

![MedEvidence 工作台进行真实 PubMed 检索](docs/screenshots/workspace.png)

## 核心功能

| 功能 | 行为 |
| --- | --- |
| 文献检索 | 中文术语映射、同义词扩展、英文检索式可查看和修改。PubMed 提供真实文献、发表日期、类型、期刊、PMID、DOI 和摘要。 |
| 筛选与排序 | PubMed 按年份和类型过滤、服务端分页。可查看原始最佳匹配顺序，或使用本页 BM25、发表日期及主动触发的 AI 重排。 |
| 证据阅读 | 查看摘要与原文、跨页选择最多 10 篇，并可逐篇移除或清空。重新提交检索时建立新的选择范围。 |
| AI 证据综述 | 逐篇提取对象、目的、方法、发现、局限和模型解读，再生成带引用的一致性、分歧、局限和综合结论。支持多文献对比、定位到逐篇证据、查看摘要及导出 Markdown。 |
| 任务管理 | MySQL 保存研究问题、PMID、状态、创建时间和结果，支持轮询、重复提交复用、超时及失败。 |

## 快速开始

两种方式任选其一，推荐方式一（只需 Docker，不必在本机安装 Java、Maven 或 MySQL）。两种方式都需要能访问 PubMed 的网络。

### 方式一：Docker Compose 一键启动（推荐）

需要 Docker Desktop 或 Docker Engine（含 Compose v2）。

```bash
git clone https://github.com/whisper-uoo/MedEvidence.git
cd MedEvidence
cp .env.example .env
```

编辑 `.env` 填写模型配置；**不填模型也能启动**，此时仅文献检索可用，AI 重排与综述会提示未配置。可直接参考下面的配置（二选一，填入自己的 API Key）：

```bash
# 智谱 BigModel：GLM-4.7-Flash 长期免费，国内直连，推荐先试这个
AI_BASE_URL='https://open.bigmodel.cn/api/paas/v4'
AI_MODEL='glm-4.7-flash'
AI_API_KEY='你的 Key'
AI_TIMEOUT='60s'
AI_ENABLE_THINKING=

# 或阿里云百炼：新用户有免费额度，模型须支持 JSON 对象输出
# AI_BASE_URL='https://dashscope.aliyuncs.com/compatible-mode/v1'
# AI_MODEL='qwen3.8-flash'
# AI_API_KEY='你的 Key'
# AI_ENABLE_THINKING='false'
```

`NCBI_EMAIL` 可选（建议填写联系邮箱）。`REVIEW_DB_*` 在 Compose 方式下无需修改，Compose 会自动把后端指向内置 MySQL。

然后启动：

```bash
docker compose up -d --build
```

Compose 会启动 MySQL 8（首次启动自动执行 `database/001`、`002`）、后端和 Nginx 静态前端。首次构建需要下载镜像和 Maven 依赖，通常需要几分钟；MySQL 首次初始化约 10–30 秒。打开 http://localhost:5173（或 http://127.0.0.1:5173），等首页状态提示读取完成后即可使用。

启动成功的自检：

```bash
docker compose ps
# 期望：mysql 为 healthy，backend 与 frontend 为 running / Up
curl -s http://localhost:8080/api/capabilities
# 配置了模型：{"code":"OK","message":"功能配置","data":{"semantic":true,"review":true}}
# 未配置模型：semantic 与 review 为 false，检索仍可用
```

页面左侧进入「模型配置」，应看到「AI 模型服务：已配置 · 待测试」和「MySQL 数据库：连接正常」；点击「测试模型连接」成功即表示 Key 可用。

常见问题：

- 8080 或 5173 被占用导致启动失败：先确认端口空闲（如 `lsof -i :8080`），或修改 `docker-compose.yml` 中的 `ports` 与 `FRONTEND_ORIGIN`。前端默认访问同主机 `8080` 端口，若改了后端端口，还需在页面加载前设置 `window.MED_EVIDENCE_API_ORIGIN`。
- 查看日志：`docker compose logs -f backend`；停止：`docker compose down`；清空数据库重来：`docker compose down -v`。
- 所有宿主机端口只发布在 `127.0.0.1`（8080、5173）；容器内后端以 `SERVER_ADDRESS=0.0.0.0`、`APP_LOCAL_ONLY=false` 运行以接受端口映射流量，仅适用于本机单用户演示，不要改成公网可访问。

### 方式二：本机手工启动（不使用 Docker）

需要 Java 17、Maven 3.6.3+、Python 3 和可访问 PubMed 的网络；使用 AI 综述还需本机 MySQL 8.x（见下文「初始化 MySQL」）。仅使用检索时可留空模型及数据库配置。以下命令为 bash 语法，Windows 建议使用方式一或 WSL / Git Bash。

```bash
git clone https://github.com/whisper-uoo/MedEvidence.git
cd MedEvidence
cp .env.example .env
# 编辑 .env：为 NCBI_EMAIL 填写实际联系邮箱；需要 AI 时填写 AI_*（示例见方式一）
set -a
source .env
set +a
mvn -f backend/pom.xml spring-boot:run
```

在另一终端启动静态前端：

```bash
python3 -m http.server 5173 --bind 127.0.0.1 --directory frontend
```

打开 http://localhost:5173（或 http://127.0.0.1:5173）。点击示例「睡眠不足是否影响大学生记忆能力」，提交检索，查看实际英文检索式。选择年份或文献类型后应用条件。配置 AI 后，可点击「AI 重排序」，或者勾选文章后点击「生成证据综述」。

前端默认按当前页面的主机名访问同主机的 `8080` 端口，因此用 `localhost` 或 `127.0.0.1` 打开都可以；如需指向其他后端地址，可在页面加载前设置 `window.MED_EVIDENCE_API_ORIGIN`。

### 工作台导航

- **研究空间**包含研究工作台、文献检索、我的文献库和检索历史。收藏与阅读清单独立；文献库最多保存 200 篇，可筛选、移除或整库导出。
- **智能分析**包含智能文献排序、证据对比、AI 证据综述和分析任务。切换页面复用内存中的当前检索、选择、重排与综述结果。分析任务列表可手动刷新状态或重新打开结果。
- **系统**提供模型配置状态、MySQL 连接与任务表读取检查，以及手动模型连接测试。模型测试会发起一次短请求。状态接口仅在本机可用，返回诊断结果，密钥与连接值由后端保管。

### 本机历史与导出

首页保留最近 8 次成功检索和最近 8 个分析任务。收藏、检索历史和任务入口记录使用当前浏览器的本地存储，换浏览器、换设备、换前端地址或清除站点数据后不会同步。任务正文和状态存放在配置的 MySQL，浏览器可用保存的任务 ID 重新查询；清空历史不会删除数据库任务。文献浏览页选择论文后，可将阅读清单导出为 Markdown 或 BibTeX；综述页面可单独导出带 PMID 引用的 Markdown。

## 配置

| 环境变量 | 说明 |
| --- | --- |
| `NCBI_EMAIL`、`NCBI_API_KEY` | NCBI 联系邮箱、可选的 API Key。单实例请求间隔至少 350 ms。 |
| `PUBMED_TIMEOUT` | 上游超时，默认 8 秒。 |
| `AI_BASE_URL`、`AI_MODEL`、`AI_API_KEY` | OpenAI 兼容服务，例如 `https://api.openai.com/v1`。模型须支持 Chat Completions JSON Object 模式及 temperature 参数。 |
| `AI_TIMEOUT`、`AI_RERANK_LIMIT` | 单次模型调用默认 25 秒（`.env.example` 预设为 `60s`，便于响应较慢的免费模型）。每次重排默认向模型提交 BM25 前 20 篇，可设为 1–50。 |
| `REVIEW_DB_URL`、`REVIEW_DB_USER`、`REVIEW_DB_PASSWORD` | MySQL JDBC 连接及业务账号。 |
| `FRONTEND_ORIGIN` | 允许的前端 CORS origin，默认 `http://localhost:5173,http://127.0.0.1:5173`（逗号分隔）。前端默认按当前页面主机名访问同主机的 8080 端口，也可用 `window.MED_EVIDENCE_API_ORIGIN` 覆盖。 |
| `SERVER_ADDRESS` | 后端监听地址，默认 `127.0.0.1`（仅本机）。Docker Compose 中设为 `0.0.0.0`。 |
| `APP_LOCAL_ONLY` | 默认 `true`：综述任务与模型诊断接口只接受回环地址请求。Docker Compose 因宿主机端口仅绑定 `127.0.0.1`，将其设为 `false`。 |

模型会收到用户的研究问题和公开文献标题及摘要。请勿输入患者身份或其他敏感资料。实际密钥不得提交到仓库。

### 阿里云百炼

将工作空间对应的 OpenAI 兼容 Base URL、支持 JSON 对象输出的模型名称和 API Key 分别写入本地 `.env` 的 `AI_BASE_URL`、`AI_MODEL`、`AI_API_KEY`。例如北京通用端点为 `https://dashscope.aliyuncs.com/compatible-mode/v1`；也可使用控制台给出的专属端点。后端会附加 `/chat/completions`，并请求 `response_format.type=json_object`。地域、工作空间和模型权限以控制台为准。 [百炼 Chat 兼容接口](https://help.aliyun.com/zh/model-studio/qwen-api-via-openai-chat-completions)

Spring Boot 读取继承的环境变量。直接运行 Maven、JAR 或 IntelliJ IDEA 时，`.env` 不会自动加载。请按上面的终端启动步骤导出 `.env`，或在 IDEA 的本地运行配置中设置环境变量。代码仓库只提交空值模板 `.env.example`。

支持思考模式的千问模型可在本地设置 `AI_ENABLE_THINKING=false`，减少结构化抽取耗时。未设置时不发送此供应商参数。长摘要任务可将 `AI_TIMEOUT` 设为 `60s`。

供应商返回 `usage` 时，后端只记录输入、输出和总 Token 数；HTTP 错误只记录状态码。日志不记录密钥、请求头、请求正文或供应商原始响应。缺失的用量值保持未知。

遇到 HTTP 403 时，请保留错误码和 request_id。百炼 `AccessDenied.Unpurchased` 表示服务未开通：使用主账号或具备 `AliyunBailianFullAccess` 权限的 RAM 账号登录百炼控制台，完成实名认证并确认调用地域。通用 Key 与 Token Plan 专属 Key 必须匹配对应端点。程序会记录脱敏错误码和 request_id，不会自动切换账户或端点。 [百炼错误码说明](https://help.aliyun.com/zh/model-studio/error-code-start)

### 初始化 MySQL

使用 MySQL 8.x 或兼容实例。以管理员身份创建数据库，并设置应用账户。将密码示例替换为本地密码：

```sql
CREATE DATABASE IF NOT EXISTS medevidence CHARACTER SET utf8mb4;
CREATE USER 'medevidence'@'localhost' IDENTIFIED BY 'REPLACE_WITH_A_LOCAL_PASSWORD';
GRANT SELECT, INSERT, UPDATE ON medevidence.* TO 'medevidence'@'localhost';
```

首次初始化按顺序执行。基线版本已有表的用户只执行尚未执行的 002：

```bash
mysql -u root -p medevidence < database/001_review_tasks.sql
mysql -u root -p medevidence < database/002_review_inputs.sql
```

在 `.env` 填写 `REVIEW_DB_URL='jdbc:mysql://localhost:3306/medevidence'`、`REVIEW_DB_USER='medevidence'` 和 `REVIEW_DB_PASSWORD` 后重启后端。

## HTTP API

响应结构为 `{code, message, data}`，错误响应的 `data` 为 `null`；未知路径（404）、不支持的请求方法（405）和非 JSON 请求体（415）同样返回该结构。

```bash
curl -fsS http://localhost:8080/api/capabilities
curl -fsS http://localhost:8080/api/literature/search \
  -H 'Content-Type: application/json' \
  -d '{"query":"睡眠不足是否影响大学生记忆能力","page":1,"limit":10}'
curl -fsS http://localhost:8080/api/literature/search \
  -H 'Content-Type: application/json' \
  -d '{"query":"asthma AND inhaled corticosteroids","fromYear":2018,"toYear":2024,"publicationType":"rct","page":2,"limit":10}'
```

`englishQuery` 覆盖自动构造的检索式。单页可取 1–50 篇。文献类型支持 `rct`、`clinical`、`systematic`、`meta` 和 `review`。使用检索返回的英文检索式及真实 PMID 触发重排或综述：

```bash
curl -fsS http://localhost:8080/api/literature/rerank \
  -H 'Content-Type: application/json' \
  -d '{"question":"metformin and type 2 diabetes","englishQuery":"metformin AND type 2 diabetes","pmids":["32897388"]}'
curl -fsS http://localhost:8080/api/reviews \
  -H 'Content-Type: application/json' \
  -d '{"question":"二甲双胍对 2 型糖尿病患者的效果？","pmids":["32897388"]}'
curl -fsS "http://localhost:8080/api/reviews/${TASK_ID}"
```

`TASK_ID` 为提交时的 `data.id`。状态为 `PENDING`、`RUNNING`、`SUCCESS`、`FAILED` 或 `TIMED_OUT`。相同问题和 PMID 集合复用进行中或已成功任务。每次综述最多发起三次模型调用（提取、综合、摘要一致性复核），不自动重试模型请求。调用共享任务剩余时间预算；队列等待也计入任务时限。任务超出 150 秒后在查询或提交时标记超时，重启前未完成的任务同样按截止时间处理。

综述任务由单个后台线程串行执行，等待队列容量为 2：已有 3 个未完成任务时，第 4 个新任务会立即返回 503 `REVIEW_BUSY`，并在数据库中记为 `FAILED / REVIEW_BUSY`。

## 项目结构与验证

- `backend/`：Java 17、Spring Boot 3.5 REST API。独立封装 PubMed、模型、BM25 与任务存储。
- `frontend/`：原生 HTML、CSS、JavaScript。独立静态部署，无构建依赖。
- `database/`：MySQL 初始化和迁移脚本。
- `docs/screenshots/`：浏览器中采集的真实工作台截图。

```bash
mvn -f backend/pom.xml verify
node --input-type=module --check < frontend/search.js
```

自动化测试使用本机模拟 PubMed 和模型返回，执行时需要绑定回环端口；以上命令需要本机已安装 Java 17 与 Maven，使用方式一的读者无需执行。前端沿用原生 JavaScript，无需打包，可用 `for file in frontend/*.js; do node --input-type=module --check < "$file" || exit; done` 检查全部模块。

### 设计与实现说明

前端界面、交互与样式由项目自行设计实现（原生 HTML/CSS/JavaScript，无第三方 UI 框架）；PubMed 检索与解析、BM25、中文术语映射、模型调用、综述引用与复核校验、任务存储、测试与文档均为项目自身实现。字体 Inter、JetBrains Mono 使用 SIL Open Font License 1.1，许可文件位于 `frontend/assets/fonts/`。

### 验收边界

| 范围 | 验证方法 |
| --- | --- |
| PubMed 检索 | 用真实 PubMed 验证中文术语扩展、真实 PMID、分页、类型与年份筛选和 BM25。 |
| MySQL 与任务 | 在真实的隔离 MySQL 实例执行 001、002，验证状态、重复提交、失败记录、截止时间清理和应用重启后读取。 |
| 重排序、提取及综述链路 | 使用真实 PubMed 文献和可控的模拟模型响应验证接口、引用与任务流程。模拟结果仅测试程序行为。 |
| 真实模型 | 2026-11-18 使用百炼 `qwen3.8-flash` 验证连接、三篇文献重排、证据提取、综述、真实 MySQL 入库和重启后读取。使用 `AI_ENABLE_THINKING=false`、`AI_TIMEOUT=60s`。 |

核查时记录 PMID 和支持各字段的摘要原句，分别检查研究对象、研究设计、结果、局限和推断范围。摘要若未提供某项信息，应标为无法核实。观察性研究中的关联不可直接作为因果结论。页面与导出均将 AI 综述标记为待人工核查。

## 限制与使用范围

- PubMed ESearch 最多可翻阅前 10,000 篇。BM25 对标题加权，分数仅在当前候选页内可比较。BM25 和 AI 评分都用于排序，无法衡量概率、证据质量或消除漏召回。中文映射词表有限，请核对检索式。 [NCBI E-utilities 参数文档](https://www.ncbi.nlm.nih.gov/sites/books/NBK25499/)
- AI 内容基于摘要，长摘要的模型输入可能被截短。结果标记缺摘要来源，并校验 PMID 与原文引句。人工仍需检查陈述是否受引用支持，尤其是因果和证据强度。AI 结果未经人工专家审核，仅用于科研信息辅助，不用于个体诊断或治疗决策。
- 综述采用本机单用户模式，后端默认绑定回环地址，任务接口拒绝非回环请求（`APP_LOCAL_ONLY=true`）。Docker Compose 仅把宿主机端口发布在 `127.0.0.1`，并在容器内关闭该检查；请勿通过公共反向代理转发这些任务接口。源码采用 MIT 许可证。自托管的 [Inter 字体](https://github.com/rsms/inter)和 [JetBrains Mono](https://github.com/JetBrains/JetBrainsMono) 使用 SIL Open Font License 1.1，许可文件位于 `frontend/assets/fonts/`。PubMed 摘要和文献内容遵循来源条款。 [NCBI 使用政策与摘要版权](https://www.ncbi.nlm.nih.gov/home/about/policies/)

### 2026-11-18 百炼真实调用记录

检索问题为“睡眠不足是否影响大学生记忆能力”。实际文献 PMID 为 25018659、28680341、36107513。重排与最终综述均通过服务端 PMID 校验；原文引句由后端提供候选片段，模型返回片段索引，后端保存对应的未改写原文。无效索引会被拒绝。旧版文本引句仍须通过逐字匹配校验。

排查过程中出现一次重排非法输出、两次综述超时和两次抽取校验失败，失败任务保存在数据库。最终成功综述任务在应用重启后读回一致。最终成功任务的提取用量为输入 2103、输出 521，综合用量为输入 642、输出 805，总计 4071 Token。整个排查中已返回用量的请求累计 15749 Token；超时请求未返回用量，未将其视为零消耗，实际计费以百炼账单为准。

人工对照发现，模型综合结论使用的“代偿性变化”并非原摘要明确报告的机制；“证据冲突”需要结合不同研究设计、终点和环境谨慎理解。因而本次通过的是接口、结构、引用关联和持久化流程验收，医学结论仍需人工逐条修订。

### 证据质量修订与复核

综述阶段同时接收结构化提取和原始摘要，排除提取阶段的模型解释字段，要求复核原文、区分行为学与生理指标、避免将不显著解释为无影响。完整展示各章节的 JSON 结构，减少模型输出格式错误。任务去重版本已更新，旧版成功结果不会被新请求复用。

2026-11-18 的后续真实任务 `ccd50ed4-1dce-4413-a794-d62ee52cb31d` 返回 SUCCESS，提取输入 2178 / 输出 802 Token，综合输入 1825 / 输出 775 Token，共 5580 Token。这是上述 4071 Token 任务之外的后续验证；排查期间另有失败请求，不代表全部费用。引用通过 PMID 和引句校验，但最终结论仍包含摘要未明确支持的“处理负荷增加或效率减弱”等推断，部分引句片段支持力度不足，必须人工核查，不能视为医学内容全面验收通过。

真实并发查询曾触发 MySQL 1213 死锁。任务连接改用 READ COMMITTED；任务启动的单条自动提交 UPDATE 仅对 1213 最多尝试三次，不重试模型请求。2026-12-10 执行后端 `verify`：22 项测试通过（后续补充至 31 项），构建成功；该自动化测试结果不代表死锁已通过真实高并发压力验证，也不代表当天重新完成了真实模型或全站验收。

### 可选真实 MySQL 集成测试

默认测试不连接数据库。要验证真实并发行为，请先在**独立测试数据库**执行 001、002，并赋予测试账户 SELECT、INSERT、UPDATE、DELETE 权限。不要指向生产数据库。通过环境变量设置 `MEDEVIDENCE_TEST_DB_URL`、`MEDEVIDENCE_TEST_DB_USER`、`MEDEVIDENCE_TEST_DB_PASSWORD`，再执行 `mvn -f backend/pom.xml verify`。测试创建唯一测试任务，并按其 ID 清理；不调用 PubMed 或模型。覆盖 20 轮、8 线程的重复提交、竞争启动与查询，以及成功保存、失败、截止时间清理和新存储实例读回。服务进程重启另做端到端验收。

任务查询仅清理当前 ID 的超时状态；提交仅清理相同去重标识的超时任务，避免轮询触发全表更新。未访问的遗留任务在下次查询或相同请求提交时按截止时间失效。

### AI 逐条依据与自动复核

新综述的每条章节陈述必须引用输入 PMID 并返回对应摘要句索引。后端验证引用覆盖、未知 PMID、越界索引和重复句索引，保存未经改写的完整原句；同一文献可用多句支持一条陈述。页面及 Markdown 导出可核对逐条依据。旧任务缺少逐条引句时会明确提示。

综合后再以原摘要复核全部提取字段和章节陈述。复核返回的条目必须完整、唯一且使用合法布尔值；未通过的提取字段被隐藏，未通过的综述陈述被剔除，页面和导出显示数量与警告。复核使用同一配置模型，仍可能漏判；该步骤不能证明语义蕴含、医学正确性或专家审核通过。引句匹配只保证来源真实，不保证模型解释正确。

对 PubMed 类型标记为 Review 的来源，额外保守隐藏部分明确因果措辞（如“会导致”）；这是有限的文字风险规则，可能误删有效表述，也不能覆盖全部因果语言。历史任务不会被改写，新请求使用更新的去重版本。

### 2026-12-12—13 完整验收记录

[真实环境验收报告](docs/acceptance-2026-12-13.md) 记录独立克隆、31 项测试（含真实 MySQL）、真实模型 Token、应用重启读回及浏览器操作。运行链路通过，AI 语义核查仍有漏判，不能将本报告理解为医学准确性全面通过。

### 2026-12-27 隔离环境复测与交付修订

在隔离 Docker 环境中用 MySQL 8.4.13 复测：`001`、`002` 迁移成功，`mvn verify` 31 项全部通过（含 2 项真实 MySQL 集成测试）；真实 PubMed 检索、仅检索模式（无模型/数据库）、本地模拟模型驱动的重排与三阶段综述、重复提交复用、非法模型输出落库、回环限制与 CORS、前端 9 个路由、导出与 390px 布局均通过。同轮补充了 Docker Compose 启动、`127.0.0.1` 访问支持、统一 404/405/415 错误结构、中文术语表扩充（约 30 个词扩充到约 100 个）与导出转义修正。真实大模型输出质量不在本轮验证范围内。
