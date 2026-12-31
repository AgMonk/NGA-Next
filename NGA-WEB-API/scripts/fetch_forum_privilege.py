#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""扫描全部版面的 view_privilege 权限页，提取“可以发布主题”的声望种类与门槛。

流程：get_all_forums 取版面索引 → 对每个版面请求 thread.php 取 `__F.sub_forums`
（排除合集：key 前缀 `t` 或 `bit & 16`）BFS 展开补齐索引（get_all_forums 漏掉的
子版面，如 fid=-61285727 的子版面 428）→ 对全部目标版面逐个请求 view_privilege。
thread.php 匿名返回 403「未登录」时用 `--cookie` / 环境变量 NGA_COOKIE 带 Cookie
重试一次，仍失败则放弃（仅计入 subforum_unauth，不算失败）。

产出（默认写入 NGA-WEB-API/data/）：
  - forum-privilege.json     结构化基线：kinds(种类ID→名称，uid 派生名不入库) + forums(fid→[[种类ID, 最低门槛], ...])
                             + forumNames(fid→版面名，仅收录 forums 中的版面)
  - forum-privilege-raw.csv  原始文本留档：fid,forum_name,topic_section（“满足以下条件可以发布主题”段原始 HTML）

仅依赖 Python 标准库；匿名访问即可（thread.php 的 403 版面可配 Cookie 兜底）。
"""

import argparse
import csv
import html as html_lib
import json
import os
import random
import re
import sys
import time
import urllib.error
import urllib.request
from datetime import datetime, timedelta, timezone

DEFAULT_API_BASE = "https://bbs.nga.cn/nuke.php"
DEFAULT_USER_AGENT = "NGA_WP_JW"
DEFAULT_DELAY = 1.5
DEFAULT_JITTER = 0.3
BACKOFF_SECONDS = [10, 30, 60]
REQUEST_TIMEOUT = 20
COOKIE_ENV = "NGA_COOKIE"
DEFAULT_MAX_DEPTH = 6

# 已人工确认的种类名称（扫描不到时也保留在 baseline 中）
KNOWN_KINDS = {
    61: "N币",
}

SECTION_H4_RE = re.compile(r"(?is)<h4\b[^>]*>(.*?)</h4>")
TAG_RE = re.compile(r"<[^>]*>")
BR_RE = re.compile(r"(?i)<br\s*/?>")
REQ_RE = re.compile(r"声望`([^`]*)`\s*(不少于|不低于|大于等于|大于|超过|≥|>=)\s*(-?\d+)")
KIND_SUFFIX_RE = re.compile(r"^(.*)\((-?\d+)\)\s*$")
UID_DERIVED_RE = re.compile(r"^用户.*\((\d+)\)的声望$")

SCRIPT_DIR = os.path.dirname(os.path.abspath(__file__))
MODULE_DIR = os.path.dirname(SCRIPT_DIR)
DEFAULT_OUT_JSON = os.path.join(MODULE_DIR, "data", "forum-privilege.json")
DEFAULT_OUT_CSV = os.path.join(MODULE_DIR, "data", "forum-privilege-raw.csv")


def normalize_text(raw_html):
    """把 HTML 片段转成用于解析的纯文本。"""
    text = BR_RE.sub("\n", raw_html)
    text = TAG_RE.sub("", text)
    text = html_lib.unescape(html_lib.unescape(text))
    return re.sub(r"[ \t]+", " ", text).strip()


def split_sections(raw_html):
    """按 <h4> 分段，返回 [(title, raw_section_html, body_html)]。"""
    matches = list(SECTION_H4_RE.finditer(raw_html))
    sections = []
    for i, m in enumerate(matches):
        title = normalize_text(m.group(1))
        end = matches[i + 1].start() if i + 1 < len(matches) else len(raw_html)
        section_start = m.start()
        body_start = m.end()
        sections.append((title, raw_html[section_start:end], raw_html[body_start:end]))
    return sections


def is_uid_derived_kind(kind, base_name):
    """判断是否为“用户xxx(uid)的声望”这种 uid 派生名称（kind == -uid）。"""
    if kind >= 0:
        return False
    m = UID_DERIVED_RE.match(base_name)
    return bool(m and int(m.group(1)) == -kind)


def parse_topic_requirements(raw_html):
    """解析“可以发布主题”段。

    返回 dict:
      has_section: bool
      raw_section: str（原始 HTML 段，供 CSV 留档）
      requirements: [(kind, threshold, derived, base_name)]
      suspicious: [str]（含“声望”但未能按规则解析的片段）
    """
    sec = next((s for s in split_sections(raw_html) if "可以发布主题" in s[0]), None)
    if sec is None:
        return {"has_section": False, "raw_section": "", "requirements": [], "suspicious": []}
    _title, raw_section, body_html = sec
    text = normalize_text(body_html).replace("\n", " ")
    requirements = []
    matched_spans = []
    for m in REQ_RE.finditer(text):
        matched_spans.append(m.span())
        full_name = m.group(1).strip()
        cmp_word = m.group(2)
        value = int(m.group(3))
        threshold = value + 1 if cmp_word in ("大于", "超过") else value
        km = KIND_SUFFIX_RE.match(full_name)
        if not km:
            # 没有 (种类ID) 后缀，无法定位种类，记入可疑列表
            continue
        base_name = km.group(1).strip()
        kind = int(km.group(2))
        derived = is_uid_derived_kind(kind, base_name)
        requirements.append((kind, threshold, derived, base_name))
    # 可疑片段：去掉已匹配部分后仍出现带反引号的“声望”条件
    suspicious = []
    if "声望`" in text:
        remainder = text
        for start, end in reversed(matched_spans):
            remainder = remainder[:start] + remainder[end:]
        if "声望`" in remainder:
            suspicious.append(remainder.strip()[:200])
    return {"has_section": True, "raw_section": raw_section, "requirements": requirements, "suspicious": suspicious}


def thread_base_from(api_base):
    """由 --base 推出同源 thread.php 地址（`.../nuke.php` → `.../thread.php`）。"""
    if api_base.endswith("/nuke.php"):
        return api_base[: -len("nuke.php")] + "thread.php"
    if "/" in api_base:
        return api_base.rsplit("/", 1)[0] + "/thread.php"
    return api_base.rstrip("/") + "/thread.php"


def build_cookie_headers(cookie, mode):
    """把 Cookie 字符串转成请求头。

    mode=cookie：直接发 `Cookie`（直连 bbs.nga.cn，GitHub Actions 用）；
    mode=x-nga-account：解析 uid/cid 发 `X-Nga-Account`（本地 nginx 反代会按它注入 Cookie）。
    """
    cookie = (cookie or "").strip()
    if not cookie:
        return {}
    if mode == "x-nga-account":
        pairs = {}
        for part in cookie.split(";"):
            if "=" in part:
                key, value = part.strip().split("=", 1)
                pairs[key.strip()] = value.strip()
        return {
            "X-Nga-Account": json.dumps(
                {"uid": pairs.get("ngaPassportUid", ""), "cid": pairs.get("ngaPassportCid", "")}
            )
        }
    return {"Cookie": cookie}


def parse_sub_forums(raw):
    """解析 __F.sub_forums，返回 [(fid, 版面名)]（仅版面条目，已排除合集）。

    形态：dict，key 为 `t<stid>`（合集）或 `<fid>`（版面），value 为
    `[id, name, desc, mirrorId, bit]`（数字键对象形态按 "0".."4" 取值）。
    合集判据：key 以 `t` 开头 或 `bit & 16`（全量实测两者完全一致）。
    """
    out = []
    if not isinstance(raw, dict):
        return out
    for key, value in raw.items():
        if isinstance(value, list) and len(value) >= 5:
            fid_raw, name_raw, bit_raw = value[0], value[1], value[4]
        elif isinstance(value, dict):
            fid_raw, name_raw, bit_raw = value.get("0"), value.get("1"), value.get("4")
        else:
            continue
        try:
            fid = int(fid_raw)
            bit = int(bit_raw or 0)
        except (TypeError, ValueError):
            continue
        if str(key).startswith("t") or (bit & 16):
            continue
        name = str(name_raw or "").strip()
        if not name:
            continue
        out.append((fid, name))
    return out


def fetch_subforums(thread_base, fid, cookie_headers, stats, failures):
    """请求单个版面的 thread.php 取子版面。

    403 未登录时带 Cookie 重试一次，仍 403 则放弃（不计入失败）；
    410/服务器忙/5xx/网络错误按 BACKOFF_SECONDS 退避重试，重试耗尽才计入失败。
    返回 (http_code, items|None, used_cookie)。
    """
    url = f"{thread_base}?fid={fid}&__output=11&__inchst=UTF8"
    attempt = 0
    used_cookie = False
    while True:
        code, body, elapsed_ms, err = http_get(url, REQUEST_TIMEOUT, cookie_headers if used_cookie else None)
        text = body.decode("utf-8", "replace") if body else ""
        busy = code == 410 or "服务器忙" in text
        stats["subforum_requests"] += 1
        if used_cookie:
            stats["subforum_cookie_requests"] += 1
        if busy:
            stats["busy_events"] += 1
        if is_retryable(code, text) and attempt < len(BACKOFF_SECONDS):
            wait = BACKOFF_SECONDS[attempt]
            attempt += 1
            stats["retries"] += 1
            print(f"[sub fid={fid}] 触发重试，等待 {wait}s", flush=True)
            time.sleep(wait)
            continue
        if code == 403 and not used_cookie and cookie_headers:
            used_cookie = True
            attempt = 0
            continue
        if code == 403:
            stats["subforum_unauth"] += 1
            print(f"[sub fid={fid}] 403 未登录，放弃（{'带 Cookie 仍失败' if used_cookie else '无 Cookie'}）", flush=True)
            return code, None, used_cookie
        if code == 404:
            stats["subforum_notfound"] += 1
            return code, None, used_cookie
        if code != 200:
            print(f"[sub fid={fid}] http={code} err={err}", flush=True)
            failures.append((fid, f"subforum {f'HTTP {code}' if code else f'network error (attempt {attempt})'}"))
            stats["subforum_failed"] += 1
            return code, None, used_cookie
        try:
            payload = json.loads(text)
            raw = ((payload.get("data") or {}).get("__F") or {}).get("sub_forums")
        except Exception as exc:
            print(f"[sub fid={fid}] 解析失败: {exc}", flush=True)
            failures.append((fid, f"subforum parse: {exc}"))
            stats["subforum_failed"] += 1
            return code, None, used_cookie
        stats["subforum_ok"] += 1
        if used_cookie:
            stats["subforum_cookie_ok"] += 1
        return code, parse_sub_forums(raw), used_cookie


def expand_index(thread_base, index_forums, cookie_headers, stats, failures, args):
    """以 get_all_forums 为种子 BFS 展开 __F.sub_forums 子版面（排除合集）。

    返回 (names_by_fid, added_fids)；names_by_fid 中索引原有名称优先。
    """
    names = dict(index_forums)
    added = []
    queue = [(fid, 0) for fid, _ in index_forums]
    expanded = set()
    t0 = time.time()
    done = 0
    total_planned = len(queue)
    while queue:
        fid, depth = queue.pop(0)
        if fid in expanded:
            continue
        expanded.add(fid)
        code, items, _used_cookie = fetch_subforums(thread_base, fid, cookie_headers, stats, failures)
        if code == 200 and items is not None:
            for sid, sname in items:
                if sid in names:
                    continue
                names[sid] = sname
                added.append(sid)
                if depth + 1 < args.max_depth:
                    queue.append((sid, depth + 1))
                    total_planned += 1
        done += 1
        if done % 20 == 0 or not queue:
            print(
                f"[sub {done}/{total_planned}] elapsed={round(time.time() - t0)}s "
                f"added={len(added)} unauth={stats['subforum_unauth']} failed={stats['subforum_failed']}",
                flush=True,
            )
        if queue:
            time.sleep(max(0.0, args.delay + random.uniform(0, max(0.0, args.jitter))))
    return names, added


def fetch_index(api_base, timeout=REQUEST_TIMEOUT):
    """获取 get_all_forums，返回 [(fid, 版面名)]（已剔除合集、按 fid 去重升序）。"""
    url = f"{api_base}?__lib=nga_index&__act=get_all_forums&__output=11&__inchst=UTF8"
    body = http_get(url, timeout)[1]
    payload = json.loads(body.decode("utf-8"))
    data = payload.get("data")
    root = data[0] if isinstance(data, list) else data
    forums = {}

    def walk(item):
        if isinstance(item, dict):
            if "fid" in item or "stid" in item or "0" in item:
                if "stid" not in item:
                    fid_raw = item.get("fid", item.get("0"))
                    try:
                        fid = int(fid_raw)
                    except (TypeError, ValueError):
                        fid = None
                    if fid is not None and fid not in forums:
                        forums[fid] = str(item.get("name") or item.get("1") or "").strip()
            for value in item.values():
                walk(value)
        elif isinstance(item, list):
            for value in item:
                walk(value)

    walk(root["all"])
    return sorted(forums.items())


def http_get(url, timeout, headers=None):
    """带 UA 的单次 GET，返回 (status, body_bytes, elapsed_ms, err)。"""
    req_headers = {"User-Agent": DEFAULT_USER_AGENT}
    if headers:
        req_headers.update(headers)
    req = urllib.request.Request(url, headers=req_headers)
    opener = urllib.request.build_opener(urllib.request.ProxyHandler({}))
    start = time.time()
    try:
        with opener.open(req, timeout=timeout) as resp:
            body = resp.read()
            return resp.status, body, (time.time() - start) * 1000, None
    except urllib.error.HTTPError as exc:
        try:
            body = exc.read()
        except Exception:
            body = b""
        return exc.code, body, (time.time() - start) * 1000, f"HTTP {exc.code}"
    except Exception as exc:  # 网络错误、超时等
        return None, b"", (time.time() - start) * 1000, str(exc)


def is_retryable(code, body_text):
    if code is None or (code is not None and code >= 500) or code == 410:
        return True
    return "服务器忙" in body_text


def fetch_privilege(api_base, fid, stats, args):
    """请求单个版面的权限页；410/服务器忙/5xx/网络错误时退避重试。"""
    attempt = 0
    while True:
        url = f"{api_base}?__lib=view_privilege&__act=view&fid={fid}&__output=11&__inchst=UTF8"
        code, body, elapsed_ms, err = http_get(url, REQUEST_TIMEOUT)
        text = body.decode("utf-8", "replace") if body else ""
        busy = code == 410 or "服务器忙" in text
        stats["requests"] += 1
        if busy:
            stats["busy_events"] += 1
        print(
            f"[fid={fid}] attempt={attempt} http={code} ms={round(elapsed_ms)}"
            + (" busy" if busy else "")
            + (f" err={err}" if err and code is None else ""),
            flush=True,
        )
        retryable = is_retryable(code, text)
        if retryable and attempt < len(BACKOFF_SECONDS):
            wait = BACKOFF_SECONDS[attempt]
            attempt += 1
            stats["retries"] += 1
            print(f"[fid={fid}] 触发重试，等待 {wait}s", flush=True)
            time.sleep(wait)
            continue
        return code, text, attempt, busy


def load_existing(out_json):
    if not os.path.exists(out_json):
        return None
    try:
        with open(out_json, "r", encoding="utf-8") as fh:
            return json.load(fh)
    except Exception:
        return None


def write_outputs(out_json, out_csv, kinds, forums, forum_names, counts):
    existing = load_existing(out_json)
    same = bool(
        existing
        and existing.get("kinds") == kinds
        and existing.get("forums") == forums
        and existing.get("forumNames") == forum_names
    )
    now = datetime.now(timezone(timedelta(hours=8))).replace(microsecond=0).isoformat()
    generated_at = existing.get("generatedAt") if same and existing.get("generatedAt") else now
    doc = {
        "version": 1,
        "generatedAt": generated_at,
        "counts": counts,
        "forumNames": forum_names,
        "kinds": kinds,
        "forums": forums,
    }
    os.makedirs(os.path.dirname(out_json), exist_ok=True)
    with open(out_json, "w", encoding="utf-8", newline="\n") as fh:
        json.dump(doc, fh, ensure_ascii=False, indent=1)
        fh.write("\n")


def write_raw_csv(out_csv, rows):
    os.makedirs(os.path.dirname(out_csv), exist_ok=True)
    with open(out_csv, "w", encoding="utf-8", newline="") as fh:
        writer = csv.writer(fh)
        writer.writerow(["fid", "forum_name", "topic_section"])
        for fid, name, section in rows:
            writer.writerow([fid, name, section])


def main():
    parser = argparse.ArgumentParser(description="扫描全部版面发布主题所需的声望门槛")
    parser.add_argument("--base", default=os.environ.get("NGA_PRIVILEGE_API_BASE", DEFAULT_API_BASE))
    parser.add_argument("--delay", type=float, default=DEFAULT_DELAY)
    parser.add_argument("--jitter", type=float, default=DEFAULT_JITTER)
    parser.add_argument("--start", type=int, default=0, help="跳过前 N 个版面（调试用）")
    parser.add_argument("--limit", type=int, default=0, help="只扫描前 N 个版面（0=全部，调试用）")
    parser.add_argument("--fid", type=int, action="append", default=None, help="只扫描指定 fid（可多次，不展开子版面）")
    parser.add_argument("--no-subforums", action="store_true", help="不通过 thread.php 展开子版面（仅用 get_all_forums 索引）")
    parser.add_argument("--max-depth", type=int, default=DEFAULT_MAX_DEPTH, help="子版面 BFS 展开的最大深度（默认 6）")
    parser.add_argument(
        "--cookie",
        default=os.environ.get(COOKIE_ENV, ""),
        help=f"thread.php 返回 403 未登录时用于重试的 Cookie 串（默认取环境变量 {COOKIE_ENV}）",
    )
    parser.add_argument(
        "--cookie-mode",
        choices=("cookie", "x-nga-account"),
        default="cookie",
        help="Cookie 发送方式：cookie=直接发 Cookie 头（直连 bbs）；x-nga-account=发 X-Nga-Account（本地 nginx 反代）",
    )
    parser.add_argument("--out", default=DEFAULT_OUT_JSON)
    parser.add_argument("--raw-csv", default=DEFAULT_OUT_CSV)
    parser.add_argument("--dry-run", action="store_true", help="不写文件，只输出统计")
    args = parser.parse_args()

    t0 = time.time()
    all_forums = fetch_index(args.base)
    stats = {
        "requests": 0,
        "busy_events": 0,
        "retries": 0,
        "ok": 0,
        "failed": 0,
        "with_section": 0,
        "with_requirement": 0,
        "multi_requirement": 0,
        "requirement_entries": 0,
        "derived_entries": 0,
        "suspicious": 0,
        "subforum_requests": 0,
        "subforum_ok": 0,
        "subforum_cookie_requests": 0,
        "subforum_cookie_ok": 0,
        "subforum_unauth": 0,
        "subforum_notfound": 0,
        "subforum_failed": 0,
    }
    kinds = {}
    forum_reqs = {}
    csv_rows = []
    failures = []

    index_by_fid = dict(all_forums)
    names_by_fid = dict(index_by_fid)
    subforum_added = []
    if args.fid:
        targets = [(fid, index_by_fid.get(fid, "")) for fid in args.fid]
    else:
        if not args.no_subforums:
            cookie_headers = build_cookie_headers(args.cookie, args.cookie_mode)
            thread_base = thread_base_from(args.base)
            print(
                f"展开子版面索引：种子 {len(all_forums)} 个，thread.php={thread_base}，"
                f"Cookie={'有' if cookie_headers else '无'}（mode={args.cookie_mode}），最大深度 {args.max_depth}",
                flush=True,
            )
            names_by_fid, subforum_added = expand_index(
                thread_base, all_forums, cookie_headers, stats, failures, args
            )
            print(f"子版面展开完成：新增 {len(subforum_added)} 个版面，总版面 {len(names_by_fid)} 个", flush=True)
        targets = sorted(names_by_fid.items())[args.start :]
        if args.limit:
            targets = targets[: args.limit]
    print(
        f"索引版面 {len(all_forums)} 个（子版面补充 {len(names_by_fid) - len(all_forums)} 个），"
        f"本次扫描 {len(targets)} 个，间隔 {args.delay}s（+随机 {args.jitter}s）",
        flush=True,
    )

    for i, (fid, name) in enumerate(targets):
        code, text, attempts, busy = fetch_privilege(args.base, fid, stats, args)
        if code == 200:
            try:
                payload = json.loads(text)
                segs = payload.get("data")
                if isinstance(segs, list):
                    raw_html = "".join(str(s) for s in segs)
                elif isinstance(segs, str):
                    raw_html = segs
                else:
                    raw_html = ""
                parsed = parse_topic_requirements(raw_html)
            except Exception as exc:
                print(f"[fid={fid}] 解析失败: {exc}", flush=True)
                failures.append((fid, f"parse: {exc}"))
                stats["failed"] += 1
                continue
            stats["ok"] += 1
            if parsed["has_section"]:
                stats["with_section"] += 1
                csv_rows.append((fid, name, parsed["raw_section"]))
            if parsed["suspicious"]:
                stats["suspicious"] += len(parsed["suspicious"])
                print(f"[fid={fid}] 可疑线索: {parsed['suspicious']}", flush=True)
            req_list = []
            for kind, threshold, derived, base_name in parsed["requirements"]:
                req_list.append([kind, threshold])
                stats["requirement_entries"] += 1
                if derived:
                    stats["derived_entries"] += 1
                else:
                    prev = kinds.get(kind)
                    if prev is not None and prev != base_name:
                        print(f"[fid={fid}] 种类 {kind} 名称冲突: '{prev}' vs '{base_name}'", flush=True)
                    kinds.setdefault(kind, base_name)
            if req_list:
                forum_reqs[fid] = req_list
                stats["with_requirement"] += 1
                if len(req_list) > 1:
                    stats["multi_requirement"] += 1
        elif code == 404:
            failures.append((fid, "HTTP 404"))
            stats["failed"] += 1
        else:
            failures.append((fid, f"HTTP {code}" if code else f"network error (attempt {attempts})"))
            stats["failed"] += 1
        if (i + 1) % 20 == 0 or (i + 1) == len(targets):
            print(
                f"[{i + 1}/{len(targets)}] elapsed={round(time.time() - t0)}s ok={stats['ok']} "
                f"failed={stats['failed']} busy={stats['busy_events']} retries={stats['retries']} "
                f"with_req={stats['with_requirement']} multi={stats['multi_requirement']}",
                flush=True,
            )
        if i < len(targets) - 1:
            time.sleep(max(0.0, args.delay + random.uniform(0, max(0.0, args.jitter))))

    # 合并人工确认的内置名称（已有/扫描到的不覆盖）
    for kind, name in KNOWN_KINDS.items():
        kinds.setdefault(kind, name)
    kinds_sorted = {str(k): kinds[k] for k in sorted(kinds)}
    forums_sorted = {str(fid): forum_reqs[fid] for fid in sorted(forum_reqs)}
    forum_names_sorted = {str(fid): names_by_fid.get(fid, "") for fid in sorted(forum_reqs)}

    elapsed = round(time.time() - t0)
    summary = {
        **stats,
        "targets": len(targets),
        "subforum_added": len(subforum_added),
        "kinds": len(kinds_sorted),
        "forums_with_requirement": len(forums_sorted),
        "elapsed_s": elapsed,
        "failures": failures,
    }
    print("SUMMARY " + json.dumps(summary, ensure_ascii=False), flush=True)

    if args.dry_run:
        return 1 if failures else 0

    counts = {
        "forums": len(targets),
        "withRequirement": len(forums_sorted),
        "kinds": len(kinds_sorted),
        "subForums": len(subforum_added),
    }
    write_outputs(args.out, args.raw_csv, kinds_sorted, forums_sorted, forum_names_sorted, counts)
    write_raw_csv(args.raw_csv, sorted(csv_rows, key=lambda r: r[0]))
    print(f"已写入 {args.out} 与 {args.raw_csv}", flush=True)
    return 1 if failures else 0


if __name__ == "__main__":
    sys.exit(main())
