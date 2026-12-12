"""Fail the production build if development fixtures or private credentials ship."""

import re
import sys
from pathlib import Path
from zipfile import ZipFile


DEVELOPMENT_MARKERS = (
    "테스트송신", "테스트수신", "가상송하", "가상수하", "가상민준", "가상서준",
    "01000000001", "01000000002", "01000000003", "01000000004",
    "시험용 정리함", "시험용 조립모형", "가상 이름·전화번호 입력 테스트",
    "이름·전화번호 자동 입력 테스트", "택배 접수 화면 진단", "개발용 진단",
    "Lorg/delivery/overlaytest/PickupDeveloperNodeProbe;",
)
CREDENTIAL_MARKERS = re.compile(
    rb"-----BEGIN (?:ENCRYPTED |RSA |EC |OPENSSH )?PRIVATE KEY-----"
    rb"|gh[pousr]_[A-Za-z0-9]{20,}|github_pat_[A-Za-z0-9_]{20,}"
    rb"|AKIA[A-Z0-9]{16}"
)
FORBIDDEN_SUFFIXES = {".jks", ".keystore", ".p8", ".p12", ".pfx", ".key", ".pem"}


def verify(path):
    errors = []
    markers = [(index, token.encode(encoding))
               for index, token in enumerate(DEVELOPMENT_MARKERS, 1)
               for encoding in ("utf-8", "utf-16-le", "utf-16-be")]
    with ZipFile(path) as apk:
        members = apk.infolist()
        dex = [member.filename for member in members if re.fullmatch(r"classes(?:\d+)?\.dex", member.filename)]
        if not dex or "AndroidManifest.xml" not in apk.namelist():
            errors.append("Missing DEX or Android manifest")
        for member in members:
            name = member.filename
            if member.is_dir():
                continue
            if Path(name).suffix.lower() in FORBIDDEN_SUFFIXES or name.endswith("/parser_tests.json"):
                errors.append(f"Forbidden file: {name}")
            payload = apk.read(member)
            for index, value in markers:
                if value in payload:
                    errors.append(f"Development fixture marker {index}: {name}")
            if CREDENTIAL_MARKERS.search(payload):
                errors.append(f"Credential signature: {name}")
    if errors:
        raise SystemExit("\n".join(dict.fromkeys(errors)))
    print(f"Production APK verified: {len(dex)} DEX files, {len(members)} archive entries")


if __name__ == "__main__":
    verify(Path(sys.argv[1]))
