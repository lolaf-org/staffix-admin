#
# Copyright © 2026 Lolaf.org
#
# Licensed under the Apache License, Version 2.0 (the "License");
# you may not use this file except in compliance with the License.
# You may obtain a copy of the License at
#
#     http://www.apache.org/licenses/LICENSE-2.0
#
# Unless required by applicable law or agreed to in writing, software
# distributed under the License is distributed on an "AS IS" BASIS,
# WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
# See the License for the specific language governing permissions and
# limitations under the License.
#

"""Takes the screenshots in docs/images/ from a running demo (staffix-admin-demo, docker compose up).

The demo's data is random, so the images are committed and retaken by hand when the UI changes, not in CI.

Usage: pip install -r docs-site/requirements-screenshots.txt && playwright install chromium, then
python3 docs-site/screenshots.py [console URL, default http://localhost:8080].
"""
import sys
from datetime import datetime, timedelta, timezone
from pathlib import Path

from playwright.sync_api import sync_playwright

IMAGES = Path(__file__).resolve().parent.parent / "docs" / "images"
ENGINE = "london-prod"
GROUP = "fund-alpha"
SESSION = "trading"
SESSION_PATH = f"/engines/{ENGINE}/groups/{GROUP}/sessions/{SESSION}"
SETTLE_MILLIS = 1500


def take_all(console):
    IMAGES.mkdir(parents=True, exist_ok=True)
    with sync_playwright() as playwright:
        browser = playwright.chromium.launch()
        page = browser.new_page(base_url=console, viewport={"width": 1440, "height": 900}, color_scheme="light")
        log_in(page)
        shoot(page, "/", "sessions-overview")
        shoot(page, SESSION_PATH, "session-status")
        shoot_tab(page, SESSION_PATH, "Settings", "session-settings")
        shoot_tab(page, SESSION_PATH, "Send message", "session-send")
        shoot(page, "/ha", "high-availability")
        shoot(page, "/alerts", "alerts")
        shoot(page, f"/metrics?engine={ENGINE}&group={GROUP}&session={SESSION}", "metrics")
        shoot(page, "/connectors", "connectors")
        shoot_logs(page)
        shoot(page, f"/trace?id={latest_order_id(page)}&engine={ENGINE}", "order-trace")
        browser.close()


def log_in(page):
    page.goto("/login")
    page.get_by_label("Username").fill("writer")
    page.get_by_label("Password").fill("writer")
    page.get_by_role("button", name="Log in").click()
    page.wait_for_url(lambda url: not url.endswith("/login"))
    page.get_by_text("Fix engine:").first.wait_for(timeout=60_000)


def shoot(page, path, name):
    page.goto(path)
    save(page, name)


def shoot_tab(page, path, tab, name):
    page.goto(path)
    page.get_by_role("tab", name=tab, exact=True).click()
    save(page, name)


def shoot_logs(page):
    page.goto(SESSION_PATH)
    page.get_by_role("tab", name="Logs", exact=True).click()
    settle(page)
    page.screenshot(path=IMAGES / "logs.png")
    page.get_by_text("35=D", exact=False).first.click()
    save(page, "decoded-message")


def latest_order_id(page):
    now = datetime.now(timezone.utc)
    window = {"from": (now - timedelta(minutes=5)).isoformat(), "to": now.isoformat()}
    query = {"engineId": ENGINE, "group": GROUP, "sessionId": SESSION, "text": "35=D", "limit": 1, **window}
    entries = page.request.get("/api/logs", params=query).json()["entries"]
    return next(field[3:] for field in entries[0]["line"].split("|") if field.startswith("11="))


def save(page, name):
    settle(page)
    page.screenshot(path=IMAGES / f"{name}.png")


def settle(page):
    page.wait_for_load_state("networkidle")
    page.wait_for_timeout(SETTLE_MILLIS)


if __name__ == "__main__":
    take_all(sys.argv[1] if len(sys.argv) > 1 else "http://localhost:8080")
