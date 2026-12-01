"""Real mobile customer journey and desktop admin edit on the isolated test service."""
import os
from pathlib import Path
from uuid import uuid4
from playwright.sync_api import sync_playwright, expect

base = os.environ["TEST_URL"]
with sync_playwright() as pw:
    executable = os.environ.get("CHROMIUM_PATH")
    browser = pw.chromium.launch(executable_path=executable)
    page = browser.new_page(viewport={"width":390,"height":844})
    errors = []
    page.on("pageerror", lambda error: errors.append(str(error)))
    page.goto(base)
    page.wait_for_load_state("networkidle")
    card = page.locator("article").filter(has=page.get_by_role("button", name="街区见面礼",exact=True))
    card.get_by_role("button", name="立即领取").click()
    page.get_by_role("button",name="创建消费者账号").click()
    page.get_by_label("账号",exact=True).fill("ui_"+uuid4().hex[:12])
    page.get_by_label("密码",exact=True).fill(uuid4().hex)
    page.get_by_role("button",name="注册并登录").click()
    expect(page.locator(".login-box")).not_to_be_visible()
    card.get_by_role("button",name="立即领取").click()
    page.get_by_role("button",name="我的卡包",exact=True).click()
    page.get_by_role("button",name="去使用",exact=True).click()
    page.get_by_role("button",name="增加桂花拿铁",exact=True).click()
    page.get_by_role("button",name="试算优惠").click()
    expect(page.get_by_text("¥22",exact=True)).to_be_visible()
    page.get_by_role("button",name="确认模拟核销").click()
    expect(page.get_by_text("优惠券已核销",exact=True)).to_be_visible()
    page.get_by_role("button",name="返回我的卡包").click()
    assert page.evaluate("document.documentElement.scrollWidth <= innerWidth")
    page.get_by_role("button",name="退出",exact=True).click()
    page.set_viewport_size({"width":1280,"height":900})
    page.get_by_role("link",name="运营后台").click()
    page.get_by_role("button",name="管理员登录").click()
    page.get_by_label("账号",exact=True).fill("admin")
    page.get_by_label("密码",exact=True).fill(os.environ["TEST_ADMIN_PASSWORD"])
    page.locator("dialog[open]").get_by_role("button",name="登录",exact=True).click()
    page.get_by_role("button",name="商品管理",exact=True).click()
    page.get_by_role("button",name="新增商品").click()
    product = "验收商品"+uuid4().hex[:8]
    page.get_by_label("商品名称",exact=True).fill(product)
    page.get_by_label("商品单价（元）").fill("12.30")
    page.get_by_role("button",name="保存商品").click()
    expect(page.get_by_text(product,exact=True)).to_be_visible()
    page.get_by_role("button",name="券活动",exact=True).click()
    page.get_by_role("button",name="新建活动").click()
    activity = "定向发券"+uuid4().hex[:8]
    page.get_by_label("活动名称",exact=True).fill(activity)
    page.get_by_label("面额（元）").fill("2")
    page.get_by_label("指定门店",exact=True).check()
    page.get_by_label("桂花巷咖啡",exact=True).check()
    page.get_by_label("指定商品",exact=True).check()
    page.get_by_label(product,exact=True).check()
    page.get_by_label("创建后立即上架").check()
    page.get_by_role("button",name="保存活动").click()
    expect(page.get_by_text(activity,exact=True)).to_be_visible()
    assert not errors,errors
    browser.close()
print("Browser passed: register, claim, wallet, quote, redeem, admin catalog and scoped campaign publishing")
