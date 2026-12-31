#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""扫描全部版面的 view_privilege 权限页，提取“可以发布主题”的声望种类与门槛。

产出（默认写入 NGA-WEB-API/data/）：
  - forum-privilege.json     结构化基线：kinds(种类ID→名称，uid 派生名不入库) + forums(fid→[[种类ID, 最低门槛], ...])
                             + forumNames(fid→版面名，仅收录 forums 中的版面)
  - forum-privilege-raw.csv  原始文本留档：fid,forum_name,topic_section（“满足以下条件可以发布主题”段原始 HTML）

仅依赖 Python 标准库；匿名访问即可，无需 Cookie。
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


def http_get(url, timeout):
    """带 UA 的单次 GET，返回 (status, body_bytes, elapsed_ms, err)。"""
    req = urllib.request.Request(url, headers={"User-Agent": DEFAULT_USER_AGENT})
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
    parser.add_argument("--fid", type=int, action="append", default=None, help="只扫描指定 fid（可多次）")
    parser.add_argument("--out", default=DEFAULT_OUT_JSON)
    parser.add_argument("--raw-csv", default=DEFAULT_OUT_CSV)
    parser.add_argument("--dry-run", action="store_true", help="不写文件，只输出统计")
    args = parser.parse_args()

    t0 = time.time()
    all_forums = fetch_index(args.base)
    if args.fid:
        targets = [(fid, dict(all_forums).get(fid, "")) for fid in args.fid]
    else:
        targets = all_forums[args.start :]
        if args.limit:
            targets = targets[: args.limit]
    print(f"索引版面 {len(all_forums)} 个，本次扫描 {len(targets)} 个，间隔 {args.delay}s（+随机 {args.jitter}s）", flush=True)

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
    }
    kinds = {}
    forum_reqs = {}
    csv_rows = []
    failures = []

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
    names_by_fid = dict(all_forums)
    forum_names_sorted = {str(fid): names_by_fid.get(fid, "") for fid in sorted(forum_reqs)}

    elapsed = round(time.time() - t0)
    summary = {
        **stats,
        "targets": len(targets),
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
    }
    write_outputs(args.out, args.raw_csv, kinds_sorted, forums_sorted, forum_names_sorted, counts)
    write_raw_csv(args.raw_csv, sorted(csv_rows, key=lambda r: r[0]))
    print(f"已写入 {args.out} 与 {args.raw_csv}", flush=True)
    return 1 if failures else 0


if __name__ == "__main__":
    sys.exit(main())
