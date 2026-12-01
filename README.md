# 附近有券

单商户 LBS 发券应用。消费者通过手机浏览器查看附近 5 公里内营业门店的优惠、领取到卡包、模拟下单并核销。运营后台支持门店坐标、商品价格、券规则、适用范围、库存、上下架和领取记录管理。

## Windows 本机启动

在项目目录执行下列命令。需要 Windows x64、Python 3.12+、JDK 21 和 Node.js 22.12+（或 24）。首次启动需要联网下载经过 SHA-256 校验的 PostgreSQL、PostGIS、Maven 及项目依赖。

```powershell
python scripts/local.py start
```

打开 [消费者首页](http://127.0.0.1:18086/) 或 [运营后台](http://127.0.0.1:18086/#/admin)。消费者通过「登录 → 创建消费者账号」注册。后台账号是 `admin`，初始密码由脚本随机生成，见本目录 `.env` 的 `ADMIN_PASSWORD`。该文件同时包含数据库密码，已加入 Git 忽略列表。已有后台账号保留首次初始化的密码。

```powershell
python scripts/local.py stop
```

应用和数据库仅监听本机，端口分别为 18086 和 55438。关闭后数据保存在当前 Windows 用户的 LocalAppData/NearbyCoupons 内。服务日志位于项目的 .runtime/server.log。此本机演示使用独立数据库集群。

## Docker Compose

具备可用的 Docker Engine 时，先在项目目录生成本地密码，再启动。

```sh
python scripts/local.py env
docker compose up --build -d
```

访问地址同上。本机模式与 Compose 共用默认网页端口，同机并行运行时在 .env 指定 APP_PORT 供 Compose 使用。使用 `docker compose down` 停止容器并保留数据卷。Compose 使用独立的应用数据库账号，数据库端口仅在容器网络可达。对外提供服务时，将入口接入 HTTPS 反向代理、设置 SECURE_COOKIE=true，并按部署环境注入密钥。全新空库可设置 MIGRATION_LOCATIONS=classpath:db/migration，仅安装业务结构。Flyway 将业务迁移和演示数据分开管理。

## 验收路径

1. 首页默认有明确标记的上海演示位置。点击位置栏可使用设备定位、搜索内置地点和门店，或输入 WGS‑84 经纬度。已有定位权限时会尝试使用真实位置。真机访问需使用 HTTPS 以申请定位权限。
2. 在上海人民广场领取「桂花巷咖啡 85 折」，刷新后仍可看到领取状态。在卡包选择该券，再选择 8.3 公里外的江畔店和一杯 32 元的桂花拿铁。试算应优惠 4.80 元，模拟应付 27.20 元。确认核销后卡包显示已使用。
3. 后台新建一张仅适用「桂花巷咖啡」（总店）的券并上架。依次切换距人民广场 4,999、5,000、5,001 米的预设位置。前两个位置展示该活动，最后一个位置移出范围。其他适用多家店的券仍可能命中另一家店。
4. 后台可以新建或停用门店和商品，选择全部或指定范围，编辑规则，增加或减少可发库存。已领券保存领取时规则和有效期。「全部」动态包含当前单商户营业门店或在售商品。

## 数据一致性

- PostgreSQL 的 geography(Point,4326) 和 GiST 索引负责空间查询。预筛给浮点计算留出 1 毫米余量，最终按椭球距离 ≤ 5,000 米判定。先排除停业门店，每张券取最近适用门店，同距按门店 ID 决定。
- 每用户每活动限领一次。领券、上下架、调整库存共用活动行锁。领取记录、规则快照和扣库存同事务提交。等待锁后读取数据库实时时间，领取期和有效期使用左闭右开区间。领后 N 天按连续 N × 24 小时计算。
- 已领状态优先于售罄。库存变更携带请求编号，同一编号重复提交只调整一次。数据库对用户与活动、券实例核销、用户与订单编号分别设置唯一约束。
- 商品价格由服务端读取，仅适用商品参与门槛和优惠计算。金额按分存储，折扣优惠金额向下取整。试算只读，核销时重新计算并核对用户确认的金额。价格变化时保留卡券，提示重新试算。确认模拟订单后写入核销记录。同一订单重试返回原结果，订单内容发生变化时要求新订单编号。
- 注册仅创建消费者，后台接口逐请求检查管理员身份。会话令牌随机生成，服务端只保存摘要，浏览器使用 HttpOnly Cookie。写请求校验应用请求头，默认同源访问。实际支付、退款以及多商户结算属于后续接入范围。

## 自动验收

启动本机版后，在独立 Python 环境安装测试依赖。集成脚本复用本机数据库进程，另建 coupons_test 数据库并在 18087 临时启动相同应用。测试会向测试库写入新的测试记录。

```powershell
python -m pip install -r tests/requirements.txt
python -m playwright install chromium
python scripts/verify_local.py --browser
node --test frontend/src/consumer.test.mjs
docker compose config --quiet
```

仅运行接口与并发测试时执行 `python scripts/verify_local.py`。可用 CHROMIUM_PATH 指定现有 Chromium 可执行文件。测试包含 100 人抢 10 张、同人并发 50 次、截止时等待锁、调库存和下架竞争、跨单互斥核销、同单重试、规则快照、权限和地理边界。浏览器流程覆盖手机端注册领券至核销，以及桌面后台新增商品、发布指定门店和商品的活动。

## 目录

| 路径 | 内容 |
|---|---|
| frontend/src | Vue 3 消费者 H5 与运营后台 |
| backend/src/main/java/local/coupons | Spring Boot、JdbcTemplate、身份会话、事务与空间查询 |
| backend/src/main/resources/db | Flyway 结构及独立演示数据迁移 |
| tests | 真实 HTTP、PostGIS 并发测试与浏览器流程 |
| scripts | 本机启动停止、Compose 角色初始化与独立库验收 |
