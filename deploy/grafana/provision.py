"""Provision the PA5 dashboard and Grafana-managed alert rules using a temporary service token."""

import argparse
import json
import pathlib
import urllib.error
import urllib.parse
import urllib.request


ASSETS = pathlib.Path(__file__).resolve().parent
FOLDER_UID = "leetkob-pa5"
FOLDER_TITLE = "LeeTKOB PA5"


def provision(base_url: str, token: str, datasource_uid: str | None) -> None:
    def request(method: str, path: str, body: dict | None = None, allow_missing: bool = False):
        payload = json.dumps(body).encode() if body is not None else None
        req = urllib.request.Request(
            base_url + path,
            data=payload,
            method=method,
            headers={
                "Authorization": f"Bearer {token}",
                "Content-Type": "application/json",
                "X-Disable-Provenance": "true",
            },
        )
        try:
            with urllib.request.urlopen(req, timeout=30) as response:
                content = response.read()
                return json.loads(content) if content else {}
        except urllib.error.HTTPError as exc:
            if exc.code == 404 and allow_missing:
                return None
            # Grafana's error message is useful, but never disclose the credential itself.
            detail = exc.read(4096).decode(errors="replace").replace(token, "[REDACTED]")
            raise RuntimeError(f"{method} {path}: HTTP {exc.code}: {detail}") from None

    sources = [item for item in request("GET", "/api/datasources") if item["type"] == "prometheus"]
    if datasource_uid is not None:
        sources = [item for item in sources if item["uid"] == datasource_uid]
    elif len(sources) > 1:
        sources = [item for item in sources if item.get("isDefault")]
    if len(sources) != 1:
        raise RuntimeError("Select the intended Prometheus datasource using --datasource-uid.")
    datasource = sources[0]["uid"]

    folder = request("GET", f"/api/folders/{FOLDER_UID}", allow_missing=True)
    if folder is None:
        request("POST", "/api/folders", {"uid": FOLDER_UID, "title": FOLDER_TITLE})
    elif folder["title"] != FOLDER_TITLE:
        raise RuntimeError("The target folder UID is already used by an unrelated folder.")

    dashboard = json.loads((ASSETS / "pa5-dashboard.json").read_text(encoding="utf-8"))
    dashboard = json.loads(json.dumps(dashboard).replace("${DS_PROMETHEUS}", datasource))
    dashboard.pop("__inputs", None)
    existing = request("GET", f"/api/dashboards/uid/{dashboard['uid']}", allow_missing=True)
    if existing is not None and existing["meta"].get("folderUid") != FOLDER_UID:
        raise RuntimeError("The target dashboard UID belongs to another folder.")
    saved = request("POST", "/api/dashboards/db", {
        "dashboard": dashboard, "folderUid": FOLDER_UID, "overwrite": True,
    })
    print("Dashboard:", base_url + saved["url"])

    for template_name in ("pa5-slo-alert.template.json", "pa5-infra-alert.template.json"):
        rule = json.loads((ASSETS / template_name).read_text(encoding="utf-8"))
        rule = json.loads(json.dumps(rule).replace("REPLACE_WITH_FOLDER_UID", FOLDER_UID)
                          .replace("REPLACE_WITH_PROMETHEUS_UID", datasource))
        rule["orgID"] = request("GET", "/api/org")["id"]
        rule_path = f"/api/v1/provisioning/alert-rules/{rule['uid']}"
        existing_rule = request("GET", rule_path, allow_missing=True)
        if existing_rule is None:
            request("POST", "/api/v1/provisioning/alert-rules", rule)
        else:
            if existing_rule["folderUID"] != FOLDER_UID:
                raise RuntimeError("The target alert UID belongs to another folder.")
            request("PUT", rule_path, rule)
        confirmed = request("GET", rule_path)
        print("Alert:", confirmed["uid"], confirmed["title"], confirmed["condition"])


def main() -> None:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--url", required=True, help="Grafana stack HTTPS base URL")
    parser.add_argument("--token-file", type=pathlib.Path, required=True)
    parser.add_argument("--datasource-uid")
    args = parser.parse_args()
    url = args.url.rstrip("/")
    parsed = urllib.parse.urlsplit(url)
    if parsed.scheme != "https" or not parsed.netloc or parsed.path or parsed.query:
        parser.error("Provide only the Grafana HTTPS stack base URL.")
    token = args.token_file.read_text(encoding="utf-8-sig").strip()
    if not token or "\n" in token:
        parser.error("The file must contain exactly one temporary service account token.")
    provision(url, token, args.datasource_uid)


if __name__ == "__main__":
    main()
