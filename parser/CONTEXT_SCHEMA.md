# 문자 분석 규칙 스키마 2

앱 1.2.109부터 지원한다. 스키마 1은 기존 파일 형태 그대로 읽고 앱의 문맥 기본값을 사용한다. 스테이징 예제는 `staging-v3/`에 있다. 운영 후보의 기존 파일에는 스키마 2를 적용하지 않았다.

## 규칙 파일

세 파일의 `schema`와 `version`을 맞추고 `manifest.json`에 최소 앱 버전과 두 규칙 파일의 SHA-256을 기록한다. `parser_rules.json`에만 `context`를 추가한다. 정규식 본문과 캡처 구조는 앱의 검증된 템플릿을 유지한다.

| 설정 | 적용 방식 |
| --- | --- |
| `tokens.sender`, `tokens.receiver` | 송수하인 라벨의 추가 표현 |
| `context.nameOrder` | `label`, `role`, `phoneLine`, `adjacentPhone`, `standalone`을 각 한 번씩 우선순위 순서로 지정. 명시적 역할 영역 안에 적용 |
| `context.nameInclude`, `context.nameExclude` | 이름 문맥에 연결된 정확 일치 값의 허용·제외. 제외가 우선 |
| `context.products`, `context.productSuffixes`, `context.productExclude` | 잔여 줄의 정확 일치 품목, 문자 그대로의 접미사, 정확 일치 금지어 |
| `context.conversationSuffixes`, `context.addressTerms` | 잔여 후보에서 대화 종결 표현과 주소 관련 표현을 제외 |
| `context.minProductScore` | 1은 안전한 잔여 문자열, 2는 품목 접미사, 3은 품목 일치부터 확정. 기본값 2. 동일 점수에 서로 다른 값이 남으면 확인 필요 |
| `context.kilos`, `context.grams` | 킬로그램과 그램으로 각각 해석할 단위 표현 |
| `context.moneyUnits` | 원 단위 금액을 적는 리터럴 단위. 환율이나 통화 변환은 지원하지 않음 |
| `tokens.quantityWords`, `tokens.quantityUnits` | 한글 수량 표현과 박스 단위 |
| `tokens.senderPays`, `tokens.receiverPays` | 선불·착불로 해석할 명시적 문구 |
| `context.requestAliases` | 전체 요청 문구를 스마일 마스터의 기존 선택지 하나에 연결. 목록·정확 일치 우선. 일치하지 않는 요청은 기존 기타 흐름으로 처리 |

새 상품 키워드, 접미사, 대화 문구, 이름 우선순위, 단위와 요청사항 별칭은 스키마 2 앱을 설치한 뒤 JSON만 갱신할 수 있다. 줄 구조를 새롭게 해석하거나 새로운 값 유형을 추출하려면 엔진 작업이 필요하다. 동일 신뢰도 충돌에서 임의로 하나를 선택하는 정책은 제공하지 않는다.

## 안전 검증

파일은 각 32KiB, 문자 입력은 8,000자다. 목록 개수와 문자열 길이를 제한하며 모든 표현은 리터럴로 처리한다. 기존 HTTPS 다운로드, SHA-256, 파일별 크기, 호환 버전, 이전 스냅샷 복원과 자동 입력 중 갱신 보류를 유지한다. 분석은 호출 시작 시 받은 규칙 스냅샷을 사용한다.

개발 진단에서 범위는 원문의 UTF-16 시작 포함·끝 제외 인덱스다. 가공 후 원문을 그대로 찾을 수 없는 항목은 해당 줄 또는 라벨 구간의 범위로 표시한다. 후보 값과 개인정보 대신 후보 유형, 우선순위, 충돌 및 제외 사유를 표시한다.
