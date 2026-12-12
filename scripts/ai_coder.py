#!/usr/bin/env python3
"""제미나이 AI Coder — jdene827/baro 전용.

GitHub 이슈(또는 `/ai` 댓글)의 요구사항대로 `app/src/**` 코드를 고쳐
`ai/issue-<번호>` 브랜치에 커밋하고 PR을 만듭니다. PR이 만들어지면
`Baro CI`(ci.yml)가 붙어 Debug APK 빌드로 검증합니다.

실행 환경(워크플로 `.github/workflows/ai-coder.yml`의 env):
  - GEMINI_API_KEY   : 저장소 Secrets (aistudio.google.com/apikey 무료 키)
  - GEMINI_MODELS    : (선택) 쉼표로 구분한 모델 폴백 목록
  - OPENROUTER_API_KEY / GROQ_API_KEY / NVIDIA_API_KEY /
    AI_FALLBACK_BASE_URL+AI_FALLBACK_API_KEY : (선택) 보조 AI 키. 있으면 Gemini 가
      막혔을 때(429/503/타임아웃/잘림 2회 이상, 또는 Gemini 키 없음) 자동으로 넘어갑니다.
      GitHub Models 추론 API 는 2026-07-30 종료되어 쓰지 않습니다.
  - ISSUE_NUMBER     : 처리할 이슈 번호
  - COMMENT_BODY     : (선택) `/ai` 댓글 본문 — 추가 지시로 함께 전달
  - GH_TOKEN         : gh CLI 인증 토큰 (워크플로가 GITHUB_TOKEN 전달)
  - GITHUB_REPOSITORY: owner/repo

로컬 확인용:
  python3 scripts/ai_coder.py --dry-run --body-file /tmp/issue.md
    → Gemini만 호출해 어떤 파일을 바꿀지 계산하고 아무 것도 쓰지/푸시하지 않음
  python3 scripts/ai_coder.py --dry-run --offline-response /tmp/gemini.json
    → API 호출 없이 응답 JSON 파싱·경로 검증만 확인
"""
from __future__ import annotations

import argparse
import json
import os
import re
import subprocess
import sys
import time
import urllib.error
import urllib.request

DEFAULT_MODELS = "gemini-4-hydrogen,gemini-3.8-flash,gemini-3.5-flash-lite"

# 추론(thinking) 토큰 예산. None 이면 thinkingConfig 를 보내지 않는다(모델 기본값).
# 65536 출력 예산 중 추론이 대부분을 먹으면 마지막 파일이 잘리므로 낮게 고정한다.
THINKING_BUDGET: int | None = 1024

# 프롬프트에 넣을 소스 본문 총량(바이트). 파일 개수 제한은 두지 않습니다.
# 2026-12-11: baro의 app/src 텍스트(약 267KB, 46개)는 전부 들어갑니다.
PROMPT_BUDGET = 900_000

# 읽어서 프롬프트에 넣는 파일
TRACK_ROOTS = ("app/src", "app/build.gradle.kts", "gradle/libs.versions.toml")
TEXT_SUFFIXES = (".kt", ".kts", ".xml", ".java", ".md", ".pro")

# 결과를 써도 되는 경로 / 절대 건드리면 안 되는 경로
WRITE_ALLOW_PREFIX = ("app/src/", "docs/")
WRITE_ALLOW_FILES = ("README.md",)
WRITE_BLOCK_PARTS = (
    ".github/",
    "keystore",
    ".jks",
    "gradle.properties",
    "google-services.json",
    ".aab",
    "mapping.txt",
    "gradlew",
    "gradle/wrapper",
    "local.properties",
)

SPEC = """\
Repository: jdene827/baro — the Android app "바로(BARO)" (applicationId app.baro).
It puts floating quick-buttons over other apps. Korean + English UI.
Version 1.2.13 (versionCode 213) is ALREADY RELEASED on Google Play, so the app must stay
installed-app compatible: change as little as possible and never break existing behaviour.

Hard rules (a violation fails the PR):
- Do NOT add, remove or upgrade any dependency, Gradle plugin, SDK level or permission.
  `org.json` (android platform) and androidx.activity.result (already used) are available.
- Do NOT touch: `.github/`, `gradle/`, `gradle.properties`, `gradlew`, `settings.gradle.kts`,
  root `build.gradle.kts`, `app/build.gradle.kts`, `app/google-services.json`, any `.jks`,
  any `.aab`, any `mapping.txt`, AdMob IDs, versionCode/versionName.
- Only edit or create files under `app/src/` (and `docs/`). Keep the existing package
  `com.example.baro` and the current file structure.
- Kotlin style already in the project: no trailing-comma-only syntax differences, Kotlin 2.x,
  Compose Material3, minSdk 24, Java 11 target. Code must compile with
  `./gradlew assembleInternalTestDebug`.
- All new user-facing text goes through `Strings.get(context, "<key>", lang)` with BOTH a `ko`
  and an `en` entry added to `app/src/main/java/com/example/baro/Strings.kt`.
- State must be read/written only through the public `AppPrefs` functions
  (`getPackage/setPackage`, `getPosition/setPosition`, `getSize/setSize`,
  `getButtonCount/setButtonCount`, `isEnabled/setEnabled`, `getCounter/setCounter`,
  `getButtonGroup/setButtonGroup`, `getMainButtonPosition/setMainButtonPosition`,
  `isPositionLocked/setPositionLocked`, `isGroupingEnabled/setGroupingEnabled`,
  `isSubButtonsVisible/setSubButtonsVisible`, `getTransparencyAlpha/setTransparencyAlpha`,
  `getLanguage/setLanguage`, `getPanelItemOrder/savePanelItemOrder`).
  The private SharedPreferences key constants are private on purpose: do not re-declare them,
  do not touch `reward_entitlement_prefs` (ad reward state) directly or indirectly.
- Return the FULL new content of every file you change (not a patch).
"""


def log(message: str) -> None:
    print(message, flush=True)


def fail(message: str, code: int = 1) -> "None":
    print(message, file=sys.stderr, flush=True)
    sys.exit(code)


class AiError(RuntimeError):
    """AI 호출·응답 실패. 다음 모델이나 보조 AI로 넘어갈 수 있는 오류."""


def run(cmd: list[str], *, check: bool = True, capture: bool = False) -> str:
    result = subprocess.run(
        cmd,
        text=True,
        check=False,
        stdout=subprocess.PIPE if capture else None,
        stderr=subprocess.PIPE if capture else None,
    )
    if check and result.returncode != 0:
        detail = (result.stderr or result.stdout or "").strip()
        fail(f"명령 실패: {' '.join(cmd)}\n{detail[:2000]}")
    return (result.stdout or "") if capture else ""


def read_text(path: str) -> str:
    try:
        with open(path, "r", encoding="utf-8", errors="replace") as handle:
            return handle.read()
    except FileNotFoundError:
        return ""


# --------------------------------------------------------------------------- 이슈 읽기


def fetch_issue(repo: str, number: str) -> tuple[str, str]:
    raw = run(
        ["gh", "api", f"repos/{repo}/issues/{number}"],
        capture=True,
    )
    data = json.loads(raw)
    return (data.get("title") or "", data.get("body") or "")


# --------------------------------------------------------------------------- 프롬프트


def tracked_files() -> list[str]:
    listing = run(["git", "ls-files", *TRACK_ROOTS], capture=True)
    return [line for line in listing.splitlines() if line.strip()]


def collect_sources() -> tuple[list[str], dict[str, str]]:
    files = tracked_files()
    included: dict[str, str] = {}
    skipped: list[str] = []
    budget = PROMPT_BUDGET
    for path in files:
        if not path.endswith(TEXT_SUFFIXES):
            continue
        try:
            size = os.path.getsize(path)
        except OSError:
            continue
        if size > budget:
            skipped.append(path)
            continue
        content = read_text(path)
        budget -= len(content.encode("utf-8"))
        included[path] = content
    return files, included


def build_prompt(
    issue_number: str,
    title: str,
    body: str,
    comment: str,
    sources: dict[str, str],
    all_files: list[str],
) -> str:
    file_list = "\n".join(all_files)
    sources_json = json.dumps(sources, ensure_ascii=False)
    return f"""You are an Android coding assistant working on the released app repository jdene827/baro.

{SPEC}

=== Issue #{issue_number}: {title} ===
{body}

=== Extra instruction from a comment (may be empty) ===
{comment}

=== Repository files (app/src, build files) ===
{file_list}

=== Current file contents (authoritative) ===
{sources_json}

Answer with ONLY valid JSON, no markdown fence, in exactly this schema:
{{
  "summary": "short Korean summary of what you changed (1-3 sentences)",
  "files": [
    {{"path": "app/src/main/java/com/example/baro/SomeFile.kt", "content": "full file content"}}
  ]
}}

Rules for the answer:
- Include every file you changed with its COMPLETE new content.
- Korean summary; code comments may be Korean, identifiers/API names stay English.
- Keep the diff minimal and focused on the issue. Do not refactor unrelated code.
- If the issue cannot be done without breaking a hard rule, return an empty "files" array and
  explain the blocker in "summary".
"""


# --------------------------------------------------------------------------- Gemini


def call_gemini(model: str, prompt: str, api_key: str, thinking_budget: int | None = None) -> dict:
    url = f"https://generativelanguage.googleapis.com/v1beta/models/{model}:generateContent"
    generation_config: dict = {
        "responseMimeType": "application/json",
        "temperature": 0.2,
        "maxOutputTokens": 65536,
    }
    # 긴 파일(FloatingAppScreen.kt 66KB)을 통째로 돌려받아야 하는데, 추론(thinking) 토큰이
    # maxOutputTokens 를 먹으면 JSON 이 중간에서 잘려 파싱에 실패한다(2026-12-11 2회 실패).
    if thinking_budget is not None:
        generation_config["thinkingConfig"] = {"thinkingBudget": thinking_budget}
    payload = json.dumps(
        {
            "contents": [{"parts": [{"text": prompt}]}],
            "generationConfig": generation_config,
        }
    ).encode("utf-8")
    request = urllib.request.Request(
        url,
        data=payload,
        headers={"Content-Type": "application/json", "x-goog-api-key": api_key},
    )
    with urllib.request.urlopen(request, timeout=240) as response:
        return json.loads(response.read().decode("utf-8"))


def ask_gemini(prompt: str, api_key: str, models: list[str]) -> tuple[dict, str]:
    """Gemini 를 순서대로 호출합니다. 모두 실패하면 AiError 를 올려 보조 AI로 넘깁니다."""
    last_error = "알 수 없는 오류"
    for round_no in range(2):
        if round_no:
            log("모든 모델이 혼잡했습니다. 20초 뒤 한 번 더 시도합니다.")
            time.sleep(20)
        for model in models:
            for attempt in range(1, 4):
                try:
                    log(f"[{model}] 호출 시도 {attempt}")
                    data = call_gemini(model, prompt, api_key, THINKING_BUDGET)
                    reason = finish_reason(data)
                    if reason == "MAX_TOKENS":
                        log(f"[{model}] 시도 {attempt} — 출력 한도(MAX_TOKENS)로 잘렸습니다. 다시 시도합니다.")
                        last_error = f"{model} → MAX_TOKENS"
                        time.sleep(5 * attempt)
                        continue
                    return data, model
                except urllib.error.HTTPError as error:
                    detail = error.read().decode("utf-8", "replace")
                    log(f"[{model}] 시도 {attempt} 실패 — HTTP {error.code}: {detail[:400]}")
                    last_error = f"{model} → HTTP {error.code}: {detail[:300]}"
                    if error.code == 400 and THINKING_BUDGET is not None and "thinking" in detail.lower():
                        log(f"[{model}] thinkingConfig 미지원 — 추론 예산 없이 다시 시도합니다.")
                        try:
                            data = call_gemini(model, prompt, api_key)
                            if finish_reason(data) == "MAX_TOKENS":
                                last_error = f"{model} → MAX_TOKENS"
                                continue
                            return data, model
                        except Exception as retry_error:  # noqa: BLE001
                            last_error = f"{model} → {type(retry_error).__name__}: {retry_error}"
                    if error.code == 429:
                        log(f"[{model}] 할당량 초과 — 이 모델은 건너뜁니다.")
                        break
                    if error.code in (400, 401, 403, 404):
                        break
                    time.sleep(5 * attempt)
                except Exception as error:  # noqa: BLE001 — 네트워크·타임아웃 모두 폴백
                    log(f"[{model}] 시도 {attempt} 실패 — {type(error).__name__}: {error}")
                    last_error = f"{model} → {type(error).__name__}: {error}"
                    time.sleep(5 * attempt)
    raise AiError(f"Gemini 호출이 모두 실패했습니다. 마지막 오류 — {last_error}")


def loads_tolerant(raw: str) -> dict:
    """Gemini가 JSON 문자열 안에 잘못된 이스케이프(\\d, \\p 등)를 넣어도 읽어 낸다."""
    attempts = [raw]
    # 문자열 안의 잘못된 \x 이스케이프를 \\x 로 바꾼 사본
    attempts.append(re.sub(r'\\(?!["\\/bfnrtu])', r'\\\\', raw))
    last: json.JSONDecodeError | None = None
    for candidate in attempts:
        for strict in (True, False):
            try:
                return json.loads(candidate, strict=strict)
            except json.JSONDecodeError as error:
                last = error
    assert last is not None
    raise last


def finish_reason(data: dict) -> str:
    try:
        return str(data["candidates"][0].get("finishReason") or "")
    except (KeyError, IndexError, TypeError, AttributeError):
        return ""


def parse_answer_text(raw: str) -> dict:
    """모델이 돌려준 본문(JSON)을 읽습니다. Gemini·보조 AI 응답에 함께 씁니다."""
    raw = raw.strip()
    if raw.startswith("```"):
        raw = raw.split("\n", 1)[1] if "\n" in raw else raw
        if raw.rstrip().endswith("```"):
            raw = raw.rstrip()[:-3]
    start, end = raw.find("{"), raw.rfind("}")
    candidate = raw[start:end + 1] if start >= 0 and end > start else raw
    for text in (raw, candidate):
        try:
            parsed = loads_tolerant(text)
        except json.JSONDecodeError:
            continue
        if isinstance(parsed, dict):
            return parsed
    log("응답을 JSON으로 읽지 못했습니다(길이 %d bytes):\n%s\n...\n%s"
        % (len(raw.encode("utf-8")), raw[:1200], raw[-600:]))
    raise AiError("응답을 JSON으로 읽지 못했습니다.")


def parse_answer(data: dict) -> dict:
    try:
        raw = data["candidates"][0]["content"]["parts"][0]["text"].strip()
    except (KeyError, IndexError, TypeError):
        raise AiError("Gemini 응답에 텍스트가 없습니다: " + json.dumps(data, ensure_ascii=False)[:800])
    try:
        return parse_answer_text(raw)
    except AiError:
        log(
            "응답 진단 — finishReason=%s, usage=%s"
            % (finish_reason(data) or "?", json.dumps(data.get("usageMetadata") or {}, ensure_ascii=False))
        )
        raise


# --------------------------------------------------------------------------- 보조 AI (폴백)
#
# 2026-07-30 GitHub Models 추론 API가 완전히 종료되었습니다. 지금 models.github.ai 는 토큰이
# 맞아도 HTTP 200 + 본문 "OK"(text/plain)만 돌려주므로, GITHUB_TOKEN 만으로 무료 보조 AI를
# 부르는 경로는 쓸 수 없습니다(파싱에서 깨져 오히려 조용한 실패가 됩니다). 대신 OpenAI 호환
# chat/completions 를 제공하는 무료 티어를 순서대로 썼습니다. 키가 등록된 제공자만 호출하므로
# 아무 것도 넣지 않으면 지금과 똑같이 Gemini 만 썼습니다.

AI_FALLBACK_HELP = (
    "보조 AI를 쓰려면 저장소 Settings → Secrets and variables → Actions 에 아래 중 하나를 등록하세요"
    "(모두 카드 없이 무료 키 발급).\n"
    "  - OPENROUTER_API_KEY  https://openrouter.ai/keys  — ':free' 모델을 자동으로 골라 쓴다(권장)\n"
    "  - GROQ_API_KEY        https://console.groq.com/keys\n"
    "  - NVIDIA_API_KEY      https://build.nvidia.com\n"
    "  - AI_FALLBACK_BASE_URL + AI_FALLBACK_API_KEY (+ AI_FALLBACK_MODELS)\n"
)

# (이름, 시작 주소, 키 환경변수, 모델 환경변수, 기본 모델, 프롬프트 입력 한도 bytes)
FALLBACK_PRESETS = (
    ("openrouter", "https://openrouter.ai/api/v1", "OPENROUTER_API_KEY", "OPENROUTER_MODELS", "", 600_000),
    ("nvidia", "https://integrate.api.nvidia.com/v1", "NVIDIA_API_KEY", "NVIDIA_MODELS", "", 200_000),
    ("groq", "https://api.groq.com/openai/v1", "GROQ_API_KEY", "GROQ_MODELS",
     "openai/gpt-oss-120b,openai/gpt-oss-20b,qwen/qwen3.8-27b", 24_000),
)

# 무료 티어는 출력 한도가 4K~8K인 모델이 많습니다. 너무 크게 요청하면 400으로 거절되므로 8192로 둡니다.
FALLBACK_MAX_OUTPUT = int(os.environ.get("AI_FALLBACK_MAX_OUTPUT_TOKENS", "8192"))


def _provider(name: str, url: str, key: str, models_env: str, defaults: str, max_prompt: int) -> dict:
    models = [item.strip() for item in (models_env or "").split(",") if item.strip()]
    return {
        "name": name,
        "base_url": url.rstrip("/"),
        "key": key,
        "models": models or [item.strip() for item in defaults.split(",") if item.strip()],
        "max_prompt": max_prompt,
    }


def fallback_providers() -> list[dict]:
    """키가 등록된 보조 AI만 앞에서부터 모읍니다."""
    providers: list[dict] = []
    custom_url = os.environ.get("AI_FALLBACK_BASE_URL", "").strip()
    custom_key = os.environ.get("AI_FALLBACK_API_KEY", "").strip()
    if custom_url and custom_key:
        providers.append(
            _provider("custom", custom_url, custom_key,
                      os.environ.get("AI_FALLBACK_MODELS", ""), "",
                      int(os.environ.get("AI_FALLBACK_MAX_PROMPT_BYTES", "240000")))
        )
    for name, url, key_env, models_env, defaults, max_prompt in FALLBACK_PRESETS:
        key = os.environ.get(key_env, "").strip()
        if key:
            providers.append(_provider(name, url, key, os.environ.get(models_env, ""), defaults, max_prompt))
    return providers


def discover_models(provider: dict) -> list[str]:
    """모델 이름을 모르면 제공자의 /models 에서 쓸 만한 것을 골라 옵니다."""
    try:
        request = urllib.request.Request(
            provider["base_url"] + "/models",
            headers={"Authorization": "Bearer " + provider["key"], "Accept": "application/json"},
        )
        with urllib.request.urlopen(request, timeout=60) as response:
            payload = json.loads(response.read().decode("utf-8", "replace"))
    except Exception as error:  # noqa: BLE001 — 모델 목록을 못 받아도 다른 제공자를 쓰면 된다
        log(f"[{provider['name']}] 모델 목록을 받지 못했습니다 — {type(error).__name__}: {error}")
        return []
    items = payload.get("data") if isinstance(payload, dict) else payload
    skip = ("embed", "whisper", "tts", "guard", "rerank", "moderation", "image", "audio", "ocr")
    picked: list[tuple[int, str]] = []
    for item in items or []:
        if not isinstance(item, dict):
            continue
        model_id = str(item.get("id") or "")
        if not model_id or any(word in model_id.lower() for word in skip):
            continue
        if provider["name"] == "openrouter" and not model_id.endswith(":free"):
            continue
        picked.append((int(item.get("context_length") or 0), model_id))
    picked.sort(reverse=True)
    return [model_id for _, model_id in picked[:3]]


def call_openai_compatible(provider: dict, model: str, prompt: str) -> str:
    """OpenAI 호환 chat/completions 호출. 본문 텍스트만 돌려줍니다."""
    body = {
        "model": model,
        "messages": [{"role": "user", "content": prompt}],
        "temperature": 0.2,
        "max_tokens": FALLBACK_MAX_OUTPUT,
        "stream": False,
    }
    request = urllib.request.Request(
        provider["base_url"] + "/chat/completions",
        data=json.dumps(body).encode("utf-8"),
        headers={
            "Content-Type": "application/json",
            "Accept": "application/json",
            "Authorization": "Bearer " + provider["key"],
            "HTTP-Referer": "https://github.com/" + os.environ.get("GITHUB_REPOSITORY", "jdene827"),
            "X-Title": "ai-coder",
        },
    )
    with urllib.request.urlopen(request, timeout=240) as response:
        raw = response.read().decode("utf-8", "replace")
    if not raw.lstrip().startswith("{"):
        # 종료된 GitHub Models 처럼 200 + "OK" 만 주는 응답을 걸러냅니다.
        raise AiError(f"{model} 응답이 JSON이 아닙니다: {raw[:200]!r}")
    data = json.loads(raw)
    try:
        content = data["choices"][0]["message"]["content"]
    except (KeyError, IndexError, TypeError):
        raise AiError(f"{model} 응답에 content가 없습니다: {json.dumps(data, ensure_ascii=False)[:400]}")
    if isinstance(content, list):
        content = "".join(part.get("text", "") for part in content if isinstance(part, dict))
    return str(content or "").strip()


def trim_sources(sources: dict[str, str], hint: str, budget: int) -> dict[str, str]:
    """보조 AI의 입력 한도에 맞춰 이슈에 나온 파일 위주로 컨텍스트를 줄입니다."""
    total = sum(len(value.encode("utf-8")) for value in sources.values())
    if total <= budget:
        return sources
    named = [path for path in sources if path in hint or os.path.basename(path) in hint]
    rest = sorted((path for path in sources if path not in named), key=lambda path: len(sources[path]))
    picked: dict[str, str] = {}
    used = 0
    for path in named + rest:
        if path in picked:
            continue
        size = len(sources[path].encode("utf-8"))
        if used + size > budget:
            continue
        picked[path] = sources[path]
        used += size
    log(f"보조 AI 입력 한도({budget:,} bytes)에 맞춰 파일 {len(sources)}개 → {len(picked)}개로 줄였습니다.")
    return picked


def ask_fallback(build_small_prompt, hint: str) -> tuple[dict, str]:
    """보조 AI를 순서대로 호출합니다. build_small_prompt(한도 bytes) 로 프롬프트를 다시 만듭니다."""
    providers = fallback_providers()
    if not providers:
        fail("Gemini가 실패했고 보조 AI 키도 등록되어 있지 않습니다.\n" + AI_FALLBACK_HELP)
    last_error = "알 수 없는 오류"
    for provider in providers:
        models = provider["models"] or discover_models(provider)
        if not models:
            log(f"[{provider['name']}] 쓸 모델이 없어 건너뜁니다.")
            continue
        small_prompt = build_small_prompt(provider["max_prompt"])
        log(f"[{provider['name']}] 보조 AI 시도 — 프롬프트 {len(small_prompt.encode('utf-8')):,} bytes, 후보 {', '.join(models)}")
        provider_blocked = False
        for model in models:
            for attempt in (1, 2):
                try:
                    log(f"[{provider['name']}/{model}] 호출 시도 {attempt}")
                    text = call_openai_compatible(provider, model, small_prompt)
                except AiError as error:  # 200 + "OK" 같은 이상 응답 — 같은 모델에 또 물을 필요 없음
                    log(f"[{provider['name']}/{model}] 시도 {attempt} 실패 — {error}")
                    last_error = f"{provider['name']}/{model} → {error}"
                    break
                except urllib.error.HTTPError as error:
                    detail = error.read().decode("utf-8", "replace")
                    log(f"[{provider['name']}/{model}] 시도 {attempt} 실패 — HTTP {error.code}: {detail[:300]}")
                    last_error = f"{provider['name']}/{model} → HTTP {error.code}"
                    if error.code in (401, 403):
                        provider_blocked = True  # 키 문제 — 이 제공자의 나머지 모델도 의미 없음
                        break
                    if error.code in (400, 404, 429):
                        break  # 모델명 문제·쿼터 — 다음 모델/제공자
                    time.sleep(5 * attempt)
                    continue
                except Exception as error:  # noqa: BLE001 — 네트워크·타임아웃 모두 다음 모델로
                    log(f"[{provider['name']}/{model}] 시도 {attempt} 실패 — {type(error).__name__}: {error}")
                    last_error = f"{provider['name']}/{model} → {type(error).__name__}: {error}"
                    time.sleep(5 * attempt)
                    continue
                try:
                    answer = parse_answer_text(text)
                except AiError as error:
                    log(f"[{provider['name']}/{model}] 응답 해석 실패 — {error}")
                    last_error = f"{provider['name']}/{model} → {error}"
                    break  # 같은 모델에 또 물어도 같으므로 다음 모델
                log(f"[{provider['name']}/{model}] 응답 {len(text)}자 — 파일 {len(answer.get('files') or [])}개")
                return answer, f"{provider['name']}/{model}"
            if provider_blocked:
                break
    fail("Gemini와 보조 AI가 모두 실패했습니다. 마지막 오류 — " + last_error)


# --------------------------------------------------------------------------- 파일 쓰기


def normalize_path(raw: object) -> str:
    path = str(raw or "").strip().replace("\\", "/")
    while path.startswith("./"):
        path = path[2:]
    return path


def is_writable(path: str) -> bool:
    if not path or path.startswith("/") or ".." in path.split("/"):
        return False
    if any(part in path for part in WRITE_BLOCK_PARTS):
        return False
    return path.startswith(WRITE_ALLOW_PREFIX) or path in WRITE_ALLOW_FILES


def apply_changes(answer: dict) -> list[str]:
    changed: list[str] = []
    for item in answer.get("files") or []:
        path = normalize_path(item.get("path", ""))
        if not is_writable(path):
            log(f"건너뜀(경로 규칙 위반): {path}")
            continue
        content = item.get("content")
        if not isinstance(content, str) or not content.strip():
            log(f"건너뜀(내용 없음): {path}")
            continue
        directory = os.path.dirname(path)
        if directory:
            os.makedirs(directory, exist_ok=True)
        with open(path, "w", encoding="utf-8") as handle:
            handle.write(content)
        changed.append(path)
        log(f"수정: {path}")
    return changed


# --------------------------------------------------------------------------- git · PR


def git_config() -> None:
    run(["git", "config", "user.name", "gemini-ai-coder[bot]"], check=False)
    run(
        ["git", "config", "user.email", "41898282+github-actions[bot]@users.noreply.github.com"],
        check=False,
    )


def commit_push_pr(repo: str, issue_number: str, title: str, summary: str, used: str) -> str:
    branch = f"ai/issue-{issue_number}"
    short_title = re.sub(r"\s+", " ", title).strip()[:120] or f"이슈 {issue_number}"
    git_config()

    run(["git", "checkout", "-B", branch])
    add_paths = ["app/src"] + [path for path in ("docs", "README.md") if os.path.exists(path)]
    run(["git", "add", "-A", *add_paths])
    staged = run(["git", "diff", "--cached", "--name-only"], capture=True).strip()
    if not staged:
        fail("커밋할 변경이 없습니다.")
    log("커밋 대상:\n" + staged)

    run(["git", "commit", "-m", f"ai: #{issue_number} {short_title}"])
    run(["git", "push", "-f", "origin", branch])

    pr_url = run(
        ["gh", "pr", "list", "--head", branch, "--json", "url", "--jq", ".[0].url // empty"],
        capture=True,
        check=False,
    ).strip()
    if not pr_url:
        body_path = "/tmp/pr_body.md"
        with open(body_path, "w", encoding="utf-8") as handle:
            handle.write(f"Closes #{issue_number}\n\n{summary}\n\n---\n🤖 AI Coder ({used})\n")
        try:
            pr_url = run(
                [
                    "gh", "pr", "create",
                    "--base", "main",
                    "--head", branch,
                    "--title", f"ai: #{issue_number} {short_title}",
                    "--body-file", body_path,
                ],
                capture=True,
            ).strip()
        except SystemExit:
            fail(
                "PR 생성에 실패했습니다. 저장소 Settings → Actions → General 에서 "
                "'Allow GitHub Actions to create and approve pull requests'를 켜야 합니다. "
                f"브랜치 {branch} 는 푸시되어 있습니다."
            )

    comment = f"🤖 AI Coder 작업 완료 ({used}) → PR: {pr_url}\n\n요약: {summary}"
    run(["gh", "issue", "comment", issue_number, "--body", comment], check=False)

    # 봇이 만든 PR의 pull_request 빌드가 action_required로 남는 경우가 있어
    # 같은 브랜치로 Baro CI를 한 번 더 직접 돌려 빌드 결과를 확보합니다.
    run(["gh", "workflow", "run", "ci.yml", "--ref", branch], check=False)

    log(f"PR: {pr_url}")
    return pr_url


# --------------------------------------------------------------------------- main


def main() -> None:
    parser = argparse.ArgumentParser(description="Gemini AI Coder (jdene827/baro)")
    parser.add_argument("--issue", default=os.environ.get("ISSUE_NUMBER", ""), help="이슈 번호")
    parser.add_argument("--repo", default=os.environ.get("GITHUB_REPOSITORY", "jdene827/baro"))
    parser.add_argument("--title", default="", help="이슈 제목 직접 지정(테스트용)")
    parser.add_argument("--body-file", default="", help="이슈 본문 파일(테스트용)")
    parser.add_argument("--comment", default=os.environ.get("COMMENT_BODY", ""))
    parser.add_argument("--models", default=os.environ.get("GEMINI_MODELS", DEFAULT_MODELS))
    parser.add_argument("--dry-run", action="store_true", help="파일을 쓰지 않고 결과만 확인")
    parser.add_argument("--offline-response", default="", help="Gemini 응답 JSON 파일(API 호출 생략)")
    args = parser.parse_args()

    issue_number = str(args.issue).strip()
    if not issue_number:
        fail("ISSUE_NUMBER(또는 --issue)가 필요합니다.")

    if args.body_file:
        title, body = args.title, read_text(args.body_file).strip()
    else:
        title, body = fetch_issue(args.repo, issue_number)
    if not (title or body):
        fail(f"이슈 #{issue_number}의 제목·본문이 비어 있습니다.")
    log(f"이슈 #{issue_number}: {title}")

    all_files, sources = collect_sources()
    log(f"프롬프트에 포함한 파일: {len(sources)}개 / 추적 파일 {len(all_files)}개")
    prompt = build_prompt(issue_number, title, body, args.comment, sources, all_files)
    log(f"프롬프트 크기: {len(prompt.encode('utf-8')):,} bytes")

    if args.offline_response:
        try:
            answer = parse_answer_text(read_text(args.offline_response))
        except AiError as error:
            fail(str(error))
        used = "offline"
    else:
        api_key = os.environ.get("GEMINI_API_KEY", "").strip()
        models = [model.strip() for model in args.models.split(",") if model.strip()]
        answer, used = None, ""
        if api_key:
            try:
                data, used = ask_gemini(prompt, api_key, models)
                answer = parse_answer(data)
            except AiError as error:
                log(f"Gemini 사용 불가 → 보조 AI로 전환합니다. ({error})")
                answer = None
        else:
            log("GEMINI_API_KEY가 비어 있습니다 → 보조 AI로 전환합니다.")
        if answer is None:
            hint = "\n".join([title, body, args.comment])

            def build_small_prompt(budget: int) -> str:
                return build_prompt(
                    issue_number, title, body, args.comment,
                    trim_sources(sources, hint, budget), all_files,
                )

            answer, used = ask_fallback(build_small_prompt, hint)

    summary = str(answer.get("summary") or "").strip() or "AI 수정 완료"
    log(f"사용 모델: {used}\n요약: {summary}")

    if args.dry_run:
        for item in answer.get("files") or []:
            path = normalize_path(item.get("path", ""))
            state = "쓸 수 있음" if is_writable(path) else "거부"
            log(f"[dry-run] {state}: {path} ({len(str(item.get('content', '')))} chars)")
        return

    changed = apply_changes(answer)
    if not changed:
        fail("적용할 파일이 없습니다(경로 규칙 위반 또는 빈 응답).")

    with open("/tmp/ai_summary.txt", "w", encoding="utf-8") as handle:
        handle.write(summary)

    commit_push_pr(args.repo, issue_number, title, summary, used)


if __name__ == "__main__":
    main()
