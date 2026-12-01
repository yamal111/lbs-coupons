-- Demo IDs below 1000 are reserved for fixtures. Operator-created rows start at 1000.
WITH origin AS (
    SELECT ST_SetSRID(ST_MakePoint(121.4737,31.2304),4326)::geography AS point
)
INSERT INTO coupon_store(id,name,address,location,active)
SELECT id,name,address,ST_Project(point,meters,radians(bearing)),active
FROM origin CROSS JOIN (VALUES
    (101,'小满茶铺 · 广场店','黄浦 · 广场东街 12 号',320,80,true),
    (102,'一笼春点心','黄浦 · 春园巷 8 号',910,20,true),
    (103,'花间信札 · 花店','黄浦 · 花市街 36 号',1180,300,true),
    (104,'麦田意面馆','黄浦 · 青石路 17 号',1960,205,true),
    (105,'回声小影院','黄浦 · 星河坊 5 号',2450,112,true),
    (106,'日和手作社','静安 · 桐荫路 27 号',3200,270,true),
    (107,'原野骑行补给站','静安 · 林荫道 68 号',4800,320,true),
    (108,'桥头冰室','虹口 · 桥头街 11 号',5000,0,true),
    (109,'小满茶铺 · 江畔店','江畔 · 水岸街 16 号',6500,40,true),
    (110,'风铃唱片行','江畔 · 江湾里 22 号',8100,45,true),
    (111,'湖畔野餐社','湖畔 · 绿道入口 3 号',11300,65,true),
    (112,'日和手作社 · 原址','黄浦 · 广场西巷 2 号',75,240,false)
) AS shops(id,name,address,meters,bearing,active);

INSERT INTO coupon_product(id,name,price_cents,active) VALUES
    (101,'茉莉鲜奶茶',2200,true),(102,'桂花青茶',1800,true),
    (103,'蟹粉小笼',3600,true),(104,'鲜肉生煎',1600,true),
    (105,'洋桔梗小花束',6800,true),(106,'桌面瓶花',8800,true),
    (107,'番茄罗勒意面',4200,true),(108,'南瓜浓汤',1800,true),
    (109,'小厅观影票',5800,true),(110,'海盐爆米花',1600,true),
    (111,'陶土体验课',12800,true),(112,'植物拓印材料包',3800,true),
    (113,'骑行补给水',900,true),(114,'燕麦能量棒',1200,true),
    (115,'红豆牛奶冰',2600,true),(116,'青柠气泡饮',1800,true),
    (117,'爵士乐黑胶唱片',16800,true),(118,'唱片清洁刷',3200,true),
    (119,'双人野餐篮',9800,true),(120,'格纹野餐垫',6900,true),
    (121,'芝麻烧饼',800,true),(122,'蜜桃乌龙',2400,true),
    (123,'黄油蒜香面包',1600,true),(124,'往季干花礼盒',5800,false);

-- claim days are relative to the migration time, so a fresh demo is immediately usable.
-- NULL valid_days selects a fixed interval. Percentage values are the percentage payable.
INSERT INTO campaign(id,name,kind,value,threshold_cents,store_scope,product_scope,store_ids,product_ids,
    claim_start,claim_end,valid_from,valid_until,valid_days,total_stock,remain_stock,online)
SELECT id,name,kind,value,threshold,
    CASE WHEN cardinality(shops)=0 THEN 'ALL' ELSE 'SPECIFIED' END,
    CASE WHEN cardinality(goods)=0 THEN 'ALL' ELSE 'SPECIFIED' END,shops,goods,
    now()+start_day*interval '1 day',now()+end_day*interval '1 day',
    CASE WHEN days IS NULL THEN now()-interval '10 days' END,
    CASE WHEN days IS NULL THEN now()+(end_day+14)*interval '1 day' END,
    days,stock,stock,online
FROM (VALUES
    (101,'小满双店茶饮减 5 元','AMOUNT',500,1800,'{101,109}','{101,102,122}',-1,90,7,240,true),
    (102,'一笼春早餐满 24 减 6','AMOUNT',600,2400,'{102}','{103,104,121}',-1,60,5,180,true),
    (103,'花间鲜花 88 折','PERCENT',88,0,'{103}','{105,106}',-1,90,NULL,100,true),
    (104,'麦田双人餐满 80 减 15','AMOUNT',1500,8000,'{104}','{}',-1,60,14,90,true),
    (105,'回声观影票 9 折','PERCENT',90,0,'{105}','{109}',-1,90,10,160,true),
    (106,'日和陶艺体验减 20 元','AMOUNT',2000,10000,'{106,112}','{111}',-1,60,NULL,45,true),
    (107,'原野骑行补给 8 折','PERCENT',80,0,'{107}','{113,114}',-1,90,3,150,true),
    (108,'桥头消暑冰品减 4 元','AMOUNT',400,1800,'{108}','{115,116}',-1,60,7,95,true),
    (109,'江畔小满满 40 减 8','AMOUNT',800,4000,'{109}','{101,102,122}',-1,90,7,80,true),
    (110,'风铃黑胶唱片 85 折','PERCENT',85,10000,'{110}','{117}',-1,90,NULL,60,true),
    (111,'湖畔双人野餐减 12 元','AMOUNT',1200,9000,'{111}','{119,120}',-1,90,14,50,true),
    (112,'街坊午餐满 50 减 8','AMOUNT',800,5000,'{102,104}','{}',-1,90,7,200,true),
    (113,'咖啡与面包 95 折','PERCENT',95,0,'{1,2,4}','{1,2,3,4}',-1,90,7,180,true),
    (114,'读书手账满 60 减 10','AMOUNT',1000,6000,'{3}','{5,6}',-1,60,NULL,70,true),
    (115,'街区通用满 100 减 15','AMOUNT',1500,10000,'{}','{}',-1,90,10,300,true),
    (116,'小满青茶尝鲜减 3 元','AMOUNT',300,0,'{101,109}','{102}',-1,30,2,3,true),
    (117,'手作材料包 9 折','PERCENT',90,0,'{106}','{112}',-1,90,14,65,true),
    (118,'鲜花预告满 80 减 12','AMOUNT',1200,8000,'{103}','{}',3,60,7,60,true),
    (119,'影院爆米花体验券','AMOUNT',500,1500,'{105}','{110}',-1,90,7,50,false),
    (120,'上一期点心节满减券','AMOUNT',500,2000,'{102}','{}',-9,-2,7,80,true)
) AS offers(id,name,kind,value,threshold,store_list,product_list,start_day,end_day,days,stock,online)
CROSS JOIN LATERAL (SELECT store_list::bigint[] AS shops, product_list::bigint[] AS goods) scopes;
