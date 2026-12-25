#!/usr/bin/env python3
"""
cleanup_releases.py
GitHub Releases Cleanup Script for Mushaf Qiyam:
1. Deletes all releases prior to the FastConformer/Zipformer era (pre-v5.6.0, non v0.7.*/v0.8.*).
2. Deletes git tag references for those deleted releases.
3. Hides superseded v5.6.0..v0.8.* releases by converting them to drafts (never deleting them).
4. Always preserves BOTH:
   - the active target release (TARGET_ACTIVE_TAG / v${APP_VERSION}), AND
   - the latest published release for each APK variant (-lite.apk and -full.apk),
     so a lite-only push never hides the latest publicly downloadable full APK.
"""

import os
import re
import sys
import json
import urllib.request
import urllib.error

TOKEN = os.environ.get("GH_TOKEN") or os.environ.get("GITHUB_TOKEN")
REPO = os.environ.get("GITHUB_REPOSITORY", "kh-saadany/mushaf-qiyam")

_app_version = os.environ.get("APP_VERSION", "").strip().lstrip("vV")
TARGET_ACTIVE_TAG = os.environ.get("TARGET_ACTIVE_TAG") or (f"v{_app_version}" if _app_version else "v0.7.8.0")
BUILD_LITE = os.environ.get("BUILD_LITE", "").strip().lower() == "true"
BUILD_FULL = os.environ.get("BUILD_FULL", "").strip().lower() == "true"

# Releases using the current architecture era that must be HIDDEN (converted to draft), never deleted
FASTCONFORMER_TAGS_TO_HIDE = {
    "v5.6.0",
    "v5.6.1",
    "v5.7.0",
    "v5.8.0",
    "v5.8.1",
    "v5.8.2",
    "v5.9.0",
    "v5.9.1",
    "v0.5.0-beta",
    "v0.5.0.1",
    "v0.5.1.0",
    "v0.7.0.0",
    "v0.7.0.1",
    "v0.7.0.2",
    "v0.7.0.3",
    "v0.7.0.4",
    "v0.7.0.5",
    "v0.7.0.6",
    "v0.7.0.7",
    "v0.7.0.8",
    "v0.7.0.9",
    "v0.7.1.0",
    "v0.7.2.0",
    "v0.7.2.1",
    "v0.7.2.2",
    "v0.7.3.0",
    "v0.7.3.1",
    "v0.7.4.0",
    "v0.7.4.1",
    "v0.7.5.0",
    "v0.7.5.1",
    "v0.7.5.2",
    "v0.7.5.3",
    "v0.7.5.4",
    "v0.7.5.5",
    "v0.7.6.0",
    "v0.7.6.1",
    "v0.7.7.0",
    "v0.7.7.1",
}


def parse_version_tuple(tag):
    """Extracts a comparable integer tuple from tags like 'v0.7.8.0' -> (0, 7, 8, 0)."""
    cleaned = (tag or "").strip().lstrip("vV")
    if not cleaned or not re.match(r"^\d+(\.\d+)*$", cleaned):
        return None
    parts = [int(p) for p in cleaned.split(".")]
    while len(parts) < 4:
        parts.append(0)
    return tuple(parts)


def release_has_variant(release, suffix):
    """Returns True if the release contains an APK asset matching suffix (e.g. '-full.apk')."""
    for asset in release.get("assets") or []:
        name = (asset.get("name") or "").lower()
        if name.endswith(suffix):
            return True
    return False


def compute_preserve_tags(releases, target_tag=TARGET_ACTIVE_TAG, build_lite=BUILD_LITE, build_full=BUILD_FULL):
    """
    Determines which release tags must stay publicly published:
    - Always preserves target_tag.
    - If build_lite is False, also preserves the highest-version published release with -lite.apk.
    - If build_full is False, also preserves the highest-version published release with -full.apk.
    """
    preserve = {target_tag}

    # Candidate published releases sorted newest-version-first
    published = [
        r for r in releases
        if not r.get("draft", False) and parse_version_tuple(r.get("tag_name", "")) is not None
    ]
    published.sort(key=lambda r: parse_version_tuple(r.get("tag_name", "")), reverse=True)

    latest_lite_tag = next((r.get("tag_name") for r in published if release_has_variant(r, "-lite.apk")), None)
    latest_full_tag = next((r.get("tag_name") for r in published if release_has_variant(r, "-full.apk")), None)

    if not build_lite and latest_lite_tag:
        preserve.add(latest_lite_tag)
    if not build_full and latest_full_tag:
        preserve.add(latest_full_tag)

    return preserve, latest_lite_tag, latest_full_tag


def api_request(endpoint, method="GET", data=None):
    url = f"https://api.github.com/repos/{REPO}/{endpoint}"
    headers = {
        "Authorization": f"Bearer {TOKEN}",
        "Accept": "application/vnd.github+json",
        "X-GitHub-Api-Version": "2022-11-28",
        "User-Agent": "MushafQiyam-Cleaner"
    }
    req = urllib.request.Request(url, method=method, headers=headers)
    if data is not None:
        req.data = json.dumps(data).encode("utf-8")
        req.add_header("Content-Type", "application/json")
    try:
        with urllib.request.urlopen(req) as resp:
            if resp.status == 204:
                return True
            body = resp.read().decode("utf-8")
            return json.loads(body) if body else True
    except urllib.error.HTTPError as e:
        err_msg = e.read().decode("utf-8") if e.fp else ""
        print(f"[{method}] {url} failed with {e.code}: {err_msg}")
        return None
    except Exception as ex:
        print(f"[{method}] {url} exception: {ex}")
        return None


def fetch_all_releases():
    all_releases = []
    page = 1
    while True:
        data = api_request(f"releases?per_page=100&page={page}")
        if not data or not isinstance(data, list) or len(data) == 0:
            break
        all_releases.extend(data)
        if len(data) < 100:
            break
        page += 1
    return all_releases


def main():
    if not TOKEN:
        print("ERROR: Neither GH_TOKEN nor GITHUB_TOKEN is set. Cannot clean releases.")
        sys.exit(1)

    print(f"=== Starting GitHub Releases Cleanup for {REPO} ===")
    print(f"Target tag: {TARGET_ACTIVE_TAG} | BUILD_LITE={BUILD_LITE} | BUILD_FULL={BUILD_FULL}")
    releases = fetch_all_releases()
    print(f"Total releases found on remote: {len(releases)}")

    preserve_tags, latest_lite_tag, latest_full_tag = compute_preserve_tags(
        releases,
        target_tag=TARGET_ACTIVE_TAG,
        build_lite=BUILD_LITE,
        build_full=BUILD_FULL,
    )
    print(f"Latest published lite tag: {latest_lite_tag} | Latest published full tag: {latest_full_tag}")
    print(f"Preserved public tags: {sorted(preserve_tags)}")

    deleted_count = 0
    hidden_count = 0

    for r in releases:
        rel_id = r.get("id")
        tag = r.get("tag_name", "")
        name = r.get("name", tag)
        is_draft = r.get("draft", False)

        if tag in preserve_tags:
            print(f"[PRESERVE] Keeping public release: {tag} ({name})")
            continue

        if tag in FASTCONFORMER_TAGS_TO_HIDE or tag.startswith("v0.7.") or tag.startswith("v0.8."):
            # Action: Hide by converting to draft
            if is_draft:
                print(f"[ALREADY HIDDEN] {tag} (ID {rel_id}) is already a draft.")
            else:
                print(f"[HIDE] Converting {tag} (ID {rel_id}) to draft...")
                patch_res = api_request(f"releases/{rel_id}", method="PATCH", data={"draft": True})
                if patch_res:
                    print(f"  -> Successfully converted {tag} to draft.")
                    hidden_count += 1
                else:
                    print(f"  -> Failed to convert {tag} to draft.")
        else:
            # Action: Delete releases prior to current model
            print(f"[DELETE] Deleting pre-FastConformer release {tag} (ID {rel_id})...")
            del_res = api_request(f"releases/{rel_id}", method="DELETE")
            if del_res:
                print(f"  -> Successfully deleted release {tag}.")
                deleted_count += 1
            else:
                print(f"  -> Failed to delete release {tag}.")

            # Also delete remote git tag reference
            if tag:
                del_tag_res = api_request(f"git/refs/tags/{tag}", method="DELETE")
                if del_tag_res:
                    print(f"  -> Deleted git tag reference: refs/tags/{tag}")

    print("\n=== Cleanup Summary ===")
    print(f"Permanently Deleted: {deleted_count} releases")
    print(f"Converted to Draft (Hidden): {hidden_count} releases")
    print(f"Preserved Public Tags: {sorted(preserve_tags)}")
    print("=== Finished Releases Cleanup ===")


if __name__ == "__main__":
    main()
