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

"""Takes the screenshots in docs/images/ from a running sandbox (see staffix-admin-sandbox/README.md).

Its data differs at each run, so the images are committed and retaken by hand when the UI changes, not in CI. Let it run
for 15 minutes first, for the metrics to have some history. A healthy sandbox has no alert to show: take that image alone,
half a minute after "docker compose stop postgres".

Usage: pip install -r docs-site/requirements-screenshots.txt && playwright install chromium, then
python3 docs-site/screenshots.py [names of the images to take, all but alerts by default].
"""
import re
import sys
from datetime import datetime, timedelta, timezone
from pathlib import Path

from playwright.sync_api import sync_playwright

IMAGES = Path(__file__).resolve().parent.parent / "docs" / "images"
CONSOLE = "http://localhost:8080"
ENGINE = "alpha-bank"
GROUP = "venue-x"
SESSION = "trading"
SESSION_PATH = f"/engines/{ENGINE}/groups/{GROUP}/sessions/{SESSION}"
SETTLE_MILLIS = 2500


def take(names):
    IMAGES.mkdir(parents=True, exist_ok=True)
    with sync_playwright() as playwright:
        browser = playwright.chromium.launch()
        page = browser.new_page(base_url=CONSOLE, viewport={"width": 1440, "height": 900}, color_scheme="light")
        log_in(page)
        for name in names:
            SHOTS[name](page)
            settle(page)
            page.screenshot(path=IMAGES / f"{name}.png")
        browser.close()


def log_in(page):
    page.goto("/login")
    page.get_by_label("Username").fill("writer")
    page.get_by_label("Password").fill("writer")
    page.get_by_role("button", name="Log in").click()
    page.wait_for_url(lambda url: not url.endswith("/login"))
    page.get_by_text("Fix engine:").first.wait_for(timeout=60_000)


def open_tab(page, tab):
    page.goto(SESSION_PATH)
    page.get_by_role("tab", name=tab, exact=True).click()


def open_status(page):
    page.goto(SESSION_PATH)
    last_15_minutes(page)


def open_metrics(page):
    page.goto(f"/metrics?engine={ENGINE}")
    last_15_minutes(page)


def last_15_minutes(page):
    page.get_by_text("15m", exact=True).first.click()


def open_components(page):
    """The leader's, as a follower lists no session using them."""
    page.goto("/ha")
    leader = page.get_by_text(re.compile(r"^\S+: leader$")).first.inner_text().removesuffix(": leader")
    page.goto(f"/components?engine={leader}")


def open_component_settings(page):
    open_components(page)
    page.get_by_text("postgres-messages-store", exact=True).click()
    settle(page)
    page.get_by_text("Message stores", exact=True).evaluate("title => title.scrollIntoView()")


def open_add_component(page):
    open_components(page)
    page.get_by_role("button", name="Add").first.click()
    page.get_by_role("dialog").get_by_role("combobox").first.click()
    page.get_by_title("JdbcMessageStore", exact=True).click()


def open_decoded_message(page):
    open_tab(page, "Logs")
    page.get_by_text("35=D", exact=False).first.click()


def latest_order_id(page):
    now = datetime.now(timezone.utc)
    window = {"from": (now - timedelta(minutes=5)).isoformat(), "to": now.isoformat()}
    query = {"engineId": ENGINE, "group": GROUP, "sessionId": SESSION, "text": "35=D", "limit": 1, **window}
    entries = page.request.get("/api/logs", params=query).json()["entries"]
    return next(field[3:] for field in entries[0]["line"].split("|") if field.startswith("11="))


def settle(page):
    page.mouse.move(0, 0)
    page.wait_for_function("() => !document.querySelector('.ant-skeleton, .ant-spin-spinning')")
    page.wait_for_timeout(SETTLE_MILLIS)


SHOTS = {
    "sessions-overview": lambda page: page.goto("/"),
    "session-status": open_status,
    "session-settings": lambda page: open_tab(page, "Settings"),
    "session-send": lambda page: open_tab(page, "Send message"),
    "high-availability": lambda page: page.goto("/ha"),
    "components": open_components,
    "component-settings": open_component_settings,
    "component-add": open_add_component,
    "alerts": lambda page: page.goto("/alerts"),
    "metrics": open_metrics,
    "logs": lambda page: open_tab(page, "Logs"),
    "decoded-message": open_decoded_message,
    "order-trace": lambda page: page.goto(f"/trace?id={latest_order_id(page)}&engine={ENGINE}"),
    "connectors": lambda page: page.goto("/connectors"),
}

if __name__ == "__main__":
    take(sys.argv[1:] or [name for name in SHOTS if name != "alerts"])
