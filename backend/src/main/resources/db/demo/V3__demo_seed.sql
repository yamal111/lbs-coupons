WITH origin AS (
    SELECT ST_SetSRID(ST_MakePoint(121.4737,31.2304),4326)::geography AS pt
)
INSERT INTO coupon_store(id,name,address,location,active)
SELECT s.id,s.name,s.address,ST_Project(pt,s.meters,radians(s.azimuth)),s.active
FROM origin CROSS JOIN (VALUES
    (1,'桂花巷咖啡','人民广场 · 桂花巷 18 号',0.0,0.0,true),
    (2,'梧桐面包房','黄浦 · 梧桐街 42 号',680.0,130.0,true),
    (3,'南窗书屋','黄浦 · 南窗路 7 号',1420.0,250.0,true),
    (4,'桂花巷咖啡 · 江畔店','江畔 · 滨江路 60 号',8300.0,40.0,true),
    (5,'南窗书屋 · 老街店','老街 · 书市路 9 号',150.0,30.0,false)
) AS s(id,name,address,meters,azimuth,active)
ON CONFLICT (id) DO NOTHING;

INSERT INTO coupon_product(id,name,price_cents,active) VALUES
    (1,'桂花拿铁',3200,true), (2,'手冲咖啡',3800,true),
    (3,'黄油可颂',1800,true), (4,'海盐贝果',1600,true),
    (5,'城市漫步手册',4900,true), (6,'手账本',2400,true)
ON CONFLICT (id) DO NOTHING;

INSERT INTO campaign(id,name,kind,value,threshold_cents,store_scope,product_scope,store_ids,product_ids,
    claim_start,claim_end,valid_from,valid_until,valid_days,total_stock,remain_stock,online) VALUES
    (1,'街区见面礼','AMOUNT',1000,3000,'ALL','ALL','{}','{}',
      now()-interval '1 day',now()+interval '90 days',NULL,NULL,7,300,300,true),
    (2,'桂花巷咖啡 85 折','PERCENT',85,0,'SPECIFIED','SPECIFIED','{1,4}','{1,2}',
      now()-interval '1 day',now()+interval '90 days',now()-interval '1 day',now()+interval '95 days',NULL,120,120,true),
    (3,'梧桐烘焙满 30 减 6','AMOUNT',600,3000,'SPECIFIED','SPECIFIED','{2}','{3,4}',
      now()-interval '1 day',now()+interval '90 days',NULL,NULL,14,80,80,true),
    (4,'南窗书屋阅读礼','AMOUNT',800,4500,'SPECIFIED','SPECIFIED','{3}','{5,6}',
      now()-interval '1 day',now()+interval '90 days',NULL,NULL,7,0,0,true),
    (5,'南窗书屋新刊周','AMOUNT',500,2000,'SPECIFIED','ALL','{3}','{}',
      now()-interval '1 day',now()+interval '90 days',NULL,NULL,7,50,50,false)
ON CONFLICT (id) DO NOTHING;
