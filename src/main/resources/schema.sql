-- alfred_db 전체 스키마. 서버 시작 시마다 실행되므로 모두 IF NOT EXISTS.
--
-- 동기화 규칙 (폰 오프라인 입력 → 다시 연결되면 자동 전송):
--   id         : 폰/브라우저가 만든 문자열 id (UUID 또는 '2027-04-EX_FX' 같은 자연키)
--   updated_at : 마지막으로 고친 시각 (밀리초). 같은 칸이 양쪽에서 바뀌면 이 값이 큰 쪽이 이긴다.
--   deleted    : 지운 기록도 남겨 둔다 (다른 기기에 '지웠다'를 전하기 위해)

-- ───────── 가계부 (money_) ─────────
-- 입력값만 저장. 누적·합계·용돈·상태는 저장하지 않고 명세 규칙대로 계산한다.
CREATE TABLE IF NOT EXISTS money_entry (
    id         VARCHAR(40)  PRIMARY KEY,
    year       INT          NOT NULL,
    month      TINYINT      NOT NULL,
    code       VARCHAR(30)  NOT NULL,
    label      VARCHAR(50),
    amount     BIGINT       NOT NULL DEFAULT 0,
    updated_at BIGINT       NOT NULL,
    deleted    BOOLEAN      NOT NULL DEFAULT FALSE,
    UNIQUE KEY uk_money_entry (year, month, code)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE IF NOT EXISTS money_setting (
    id              VARCHAR(40) PRIMARY KEY,
    year            INT         NOT NULL,
    base_month      TINYINT     NOT NULL DEFAULT 1,
    tight_threshold BIGINT      NOT NULL DEFAULT 20000,
    updated_at      BIGINT      NOT NULL,
    deleted         BOOLEAN     NOT NULL DEFAULT FALSE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE IF NOT EXISTS money_goal (
    id         VARCHAR(40) PRIMARY KEY,
    year       INT         NOT NULL,
    gkey       VARCHAR(10) NOT NULL,
    target     BIGINT      NOT NULL DEFAULT 0,
    updated_at BIGINT      NOT NULL,
    deleted    BOOLEAN     NOT NULL DEFAULT FALSE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE IF NOT EXISTS money_carryover (
    id         VARCHAR(40) PRIMARY KEY,
    year       INT         NOT NULL,
    ckey       VARCHAR(30) NOT NULL,
    amount     BIGINT,
    pct        DOUBLE,
    updated_at BIGINT      NOT NULL,
    deleted    BOOLEAN     NOT NULL DEFAULT FALSE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

-- ───────── 주짓수 (bjj_) ─────────
CREATE TABLE IF NOT EXISTS bjj_profile (
    id             VARCHAR(40) PRIMARY KEY,
    belt           VARCHAR(20) NOT NULL,
    stripes        TINYINT     NOT NULL DEFAULT 0,
    started_on     DATE        NOT NULL,
    last_stripe_on DATE,
    updated_at     BIGINT      NOT NULL,
    deleted        BOOLEAN     NOT NULL DEFAULT FALSE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE IF NOT EXISTS bjj_session (
    id              VARCHAR(40) PRIMARY KEY,
    session_date    DATE        NOT NULL,
    class_type      VARCHAR(20) NOT NULL DEFAULT 'GI',
    took_class      BOOLEAN,
    duration_min    INT,
    techniques      VARCHAR(500),
    sparring_rounds INT,
    sparring_note   VARCHAR(500),
    memo            TEXT,
    updated_at      BIGINT      NOT NULL,
    deleted         BOOLEAN     NOT NULL DEFAULT FALSE,
    INDEX idx_bjj_session_date (session_date)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE IF NOT EXISTS bjj_competition (
    id         VARCHAR(40)  PRIMARY KEY,
    name       VARCHAR(100) NOT NULL,
    comp_date  DATE         NOT NULL,
    location   VARCHAR(100),
    division   VARCHAR(100),
    result     VARCHAR(50),
    memo       TEXT,
    updated_at BIGINT       NOT NULL,
    deleted    BOOLEAN      NOT NULL DEFAULT FALSE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

-- ───────── 몸 (body_) ─────────
CREATE TABLE IF NOT EXISTS body_weight (
    id          VARCHAR(40)  PRIMARY KEY,
    record_date DATE         NOT NULL,
    kg          DECIMAL(5,1) NOT NULL,
    memo        VARCHAR(200),
    updated_at  BIGINT       NOT NULL,
    deleted     BOOLEAN      NOT NULL DEFAULT FALSE,
    INDEX idx_body_weight_date (record_date)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

-- 하루 식단 합계 (12/9: 구독 없이 직접 적기 — 칼로리·단백질은 무료 AI 앱 등으로 계산해서). 하루 한 줄 id = meal-YYYY-MM-DD
CREATE TABLE IF NOT EXISTS body_meal (
    id          VARCHAR(40)  PRIMARY KEY,
    meal_date   DATE         NOT NULL,
    kcal        INT,
    protein     INT,
    memo        VARCHAR(500),
    updated_at  BIGINT       NOT NULL,
    deleted     BOOLEAN      NOT NULL DEFAULT FALSE,
    INDEX idx_body_meal_date (meal_date)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE IF NOT EXISTS body_goal (
    id          VARCHAR(40)  PRIMARY KEY,
    target_kg   DECIMAL(5,1) NOT NULL,
    target_date DATE         NOT NULL,
    memo        VARCHAR(200),
    updated_at  BIGINT       NOT NULL,
    deleted     BOOLEAN      NOT NULL DEFAULT FALSE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

-- ───────── 공부 (study_) ─────────
CREATE TABLE IF NOT EXISTS study_log (
    id         VARCHAR(40)  PRIMARY KEY,
    study_date DATE         NOT NULL,
    subject    VARCHAR(50)  NOT NULL,
    minutes    INT,
    content    VARCHAR(500),
    updated_at BIGINT       NOT NULL,
    deleted    BOOLEAN      NOT NULL DEFAULT FALSE,
    INDEX idx_study_date (study_date)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

-- ───────── 일정 (schedule_) ─────────
CREATE TABLE IF NOT EXISTS schedule_event (
    id         VARCHAR(40)  PRIMARY KEY,
    title      VARCHAR(100) NOT NULL,
    start_at   DATETIME     NOT NULL,
    end_at     DATETIME,
    all_day    BOOLEAN      NOT NULL DEFAULT FALSE,
    remind_min INT,
    memo       VARCHAR(500),
    done       BOOLEAN      NOT NULL DEFAULT FALSE,
    updated_at BIGINT       NOT NULL,
    deleted    BOOLEAN      NOT NULL DEFAULT FALSE,
    INDEX idx_schedule_start (start_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE IF NOT EXISTS schedule_dday (
    id          VARCHAR(40)  PRIMARY KEY,
    title       VARCHAR(100) NOT NULL,
    target_date DATE         NOT NULL,
    category    VARCHAR(20)  NOT NULL DEFAULT 'ETC',
    repeat_type VARCHAR(10)  NOT NULL DEFAULT 'NONE',
    pinned      BOOLEAN      NOT NULL DEFAULT FALSE,
    memo        VARCHAR(500),
    updated_at  BIGINT       NOT NULL,
    deleted     BOOLEAN      NOT NULL DEFAULT FALSE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE IF NOT EXISTS schedule_feed (
    id    TINYINT     PRIMARY KEY,
    token VARCHAR(64) NOT NULL
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

-- 2026 양식 가계부 (항목이 자유롭게 늘어나는 표들). tbl: INCOME / JPY_EXP / SAVE / KRW / ASSET / DEBT / SOCIAL
CREATE TABLE IF NOT EXISTS money_row (
    id         VARCHAR(40)  PRIMARY KEY,
    year       INT          NOT NULL,
    month      TINYINT      NOT NULL,
    tbl        VARCHAR(10)  NOT NULL,
    cat        VARCHAR(30),
    label      VARCHAR(60),
    amount     BIGINT       NOT NULL DEFAULT 0,
    qty        DOUBLE,
    total      BIGINT,
    sort       INT          NOT NULL DEFAULT 0,
    updated_at BIGINT       NOT NULL,
    deleted    BOOLEAN      NOT NULL DEFAULT FALSE,
    INDEX idx_money_row (year, month, tbl)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

-- 몸 기본 정보 (키 → BMI 계산)
CREATE TABLE IF NOT EXISTS body_profile (
    id         VARCHAR(40)  PRIMARY KEY,
    height_cm  DECIMAL(5,1) NOT NULL,
    birth_date  DATE         NULL,                     -- 태어난 날 (홈 위쪽에 작게)
    updated_at BIGINT       NOT NULL,
    deleted    BOOLEAN      NOT NULL DEFAULT FALSE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

-- ───────── 지갑: 계좌·현금·카드, 상세 지출, 카드값 (money_) ─────────
-- 잔액 = 시작 잔액(opening_date 기준) + 그 뒤의 거래. '최신화'는 시작 잔액·날짜를 다시 맞추는 것.
CREATE TABLE IF NOT EXISTS money_account (
    id              VARCHAR(40)  PRIMARY KEY,
    name            VARCHAR(50)  NOT NULL,
    kind            VARCHAR(10)  NOT NULL,             -- CASH(지갑), BANK(은행), CARD(신용카드), ENVELOPE(따로 빼둔 돈)
    role            VARCHAR(10)  NULL,                 -- SAVE(기준·저금) / LIVING(생활비) / POCKET(용돈)
    in_budget       BOOLEAN      NOT NULL DEFAULT TRUE, -- 하루 예산에 넣는지
    opening_balance BIGINT       NOT NULL DEFAULT 0,
    opening_date    DATE         NOT NULL,
    pay_day         TINYINT,                           -- 카드: 매월 결제일
    pay_account     VARCHAR(40),                       -- 카드: 결제 계좌
    sort            INT          NOT NULL DEFAULT 0,
    memo            VARCHAR(200),
    updated_at      BIGINT       NOT NULL,
    deleted         BOOLEAN      NOT NULL DEFAULT FALSE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE IF NOT EXISTS money_tx (
    id          VARCHAR(60)  PRIMARY KEY,
    tx_date     DATE         NOT NULL,
    kind        VARCHAR(10)  NOT NULL,                 -- EXPENSE, INCOME, TRANSFER(인출·이체)
    account_id  VARCHAR(40)  NOT NULL,                 -- 어디서 (지출·이체의 출발 / 수입이 들어간 곳)
    to_account  VARCHAR(40),                           -- 이체 도착 (예: 은행→지갑)
    amount      BIGINT       NOT NULL,
    place       VARCHAR(100),                          -- 어디서
    item        VARCHAR(200),                          -- 무엇을
    category    VARCHAR(30),                           -- 식비, 생활, 교통 ...
    essential   BOOLEAN      NOT NULL DEFAULT FALSE,   -- 꼭 필요한 지출 (절약 점수에서 뺌)
    planned     BOOLEAN      NOT NULL DEFAULT FALSE,   -- 예정 (아직 안 씀)
    bill_month  CHAR(7),                               -- 카드: 몇 월 카드값에 들어가는지 (YYYY-MM)
    memo        VARCHAR(300),
    updated_at  BIGINT       NOT NULL,
    deleted     BOOLEAN      NOT NULL DEFAULT FALSE,
    INDEX idx_money_tx_date (tx_date)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE IF NOT EXISTS money_bill (                -- 카드값 (명세서 금액). 없으면 그 달 카드 사용 합계
    id          VARCHAR(60)  PRIMARY KEY,
    account_id  VARCHAR(40)  NOT NULL,
    bill_month  CHAR(7)      NOT NULL,                 -- 결제되는 달
    due_date    DATE         NOT NULL,
    amount      BIGINT       NOT NULL,
    paid        BOOLEAN      NOT NULL DEFAULT FALSE,
    reserved    BIGINT       NULL DEFAULT 0,           -- 이 카드값 중 이미 생활비 통장(생활비통장)에 넣어 둔 돈 (쓰면 안 되는 돈)
    memo        VARCHAR(200),
    updated_at  BIGINT       NOT NULL,
    deleted     BOOLEAN      NOT NULL DEFAULT FALSE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

-- ───────── 하루 6가지 (habit_): 수면·금연·금주·절약·주짓수·공부 ─────────
CREATE TABLE IF NOT EXISTS habit_day (
    id          VARCHAR(40)  PRIMARY KEY,              -- 'YYYY-MM-DD'
    day         DATE         NOT NULL,
    bed_time    VARCHAR(5),                            -- 잔 시간 '23:40' (전날 밤)
    wake_time   VARCHAR(5),                            -- 일어난 시간 '07:05'
    no_smoke    BOOLEAN,                               -- 오늘 담배 안 피움 (NULL = 기록 안 함)
    no_drink    BOOLEAN,                               -- 오늘 술 안 마심
    memo        VARCHAR(300),
    updated_at  BIGINT       NOT NULL,
    deleted     BOOLEAN      NOT NULL DEFAULT FALSE,
    UNIQUE KEY uk_habit_day (day)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE IF NOT EXISTS habit_setting (
    id            VARCHAR(40) PRIMARY KEY,             -- 'me'
    wake_target   VARCHAR(5)  NOT NULL DEFAULT '07:00',
    bed_target    VARCHAR(5)  NOT NULL DEFAULT '00:00',
    sleep_hours   DOUBLE      NOT NULL DEFAULT 7,
    smoke_start   DATE,                                -- 금연 시작일
    drink_start   DATE,                                -- 금주 시작일
    updated_at    BIGINT      NOT NULL,
    deleted       BOOLEAN     NOT NULL DEFAULT FALSE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

-- ───────── 고정 지출: 매달 나가는 돈과 '이번 달 나갔나' 체크 (money_) ─────────
CREATE TABLE IF NOT EXISTS money_fixed (
    id          VARCHAR(40)  PRIMARY KEY,
    name        VARCHAR(50)  NOT NULL,                 -- 전기비, 통신비, 유튜브 …
    flow        VARCHAR(4)   NOT NULL DEFAULT 'OUT',   -- OUT 나가는 돈 / IN 들어오는 돈
    amount      BIGINT       NOT NULL DEFAULT 0,       -- 기본 금액 (달마다 다르면 그 달 체크에서 바꿈)
    currency    CHAR(3)      NOT NULL DEFAULT 'JPY',   -- JPY / KRW
    pay_day     TINYINT,                               -- 대략 몇 일에 나가는지
    start_month CHAR(7),                               -- 이 달(YYYY-MM)부터 (비우면 처음부터)
    end_month   CHAR(7),                               -- 이 달(YYYY-MM)까지 (비우면 계속)
    account_id  VARCHAR(40),                           -- 어느 계좌에서 (KRW 는 비워 둠)
    category    VARCHAR(30),
    sort        INT          NOT NULL DEFAULT 0,
    active      BOOLEAN      NOT NULL DEFAULT TRUE,
    memo        VARCHAR(200),
    updated_at  BIGINT       NOT NULL,
    deleted     BOOLEAN      NOT NULL DEFAULT FALSE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE IF NOT EXISTS money_fixed_pay (           -- id = 'YYYY-MM:고정지출id'
    id          VARCHAR(60)  PRIMARY KEY,
    month       CHAR(7)      NOT NULL,
    fixed_id    VARCHAR(40)  NOT NULL,
    amount      BIGINT       NOT NULL DEFAULT 0,
    paid        BOOLEAN      NOT NULL DEFAULT FALSE,
    paid_date   DATE,
    memo        VARCHAR(200),
    updated_at  BIGINT       NOT NULL,
    deleted     BOOLEAN      NOT NULL DEFAULT FALSE,
    INDEX idx_fixed_pay_month (month)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

-- ───────── 주짓수: 이번 주 연습할 자세 하나 (id = 그 주 화요일 'YYYY-MM-DD') ─────────
CREATE TABLE IF NOT EXISTS bjj_week (
    id          VARCHAR(40)  PRIMARY KEY,
    week_start  DATE         NOT NULL,
    title       VARCHAR(100) NOT NULL,
    memo        VARCHAR(500),
    done        BOOLEAN      NOT NULL DEFAULT FALSE,
    updated_at  BIGINT       NOT NULL,
    deleted     BOOLEAN      NOT NULL DEFAULT FALSE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

-- ───────── 공부: 이번 주 할 것 하나 (id = 그 주 월요일 'YYYY-MM-DD') ─────────
CREATE TABLE IF NOT EXISTS study_week (
    id          VARCHAR(40)  PRIMARY KEY,
    week_start  DATE         NOT NULL,
    title       VARCHAR(100) NOT NULL,
    memo        VARCHAR(500),
    done        BOOLEAN      NOT NULL DEFAULT FALSE,
    updated_at  BIGINT       NOT NULL,
    deleted     BOOLEAN      NOT NULL DEFAULT FALSE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

-- ───────── 공부: 과목 설정 · 단어장 ─────────
CREATE TABLE IF NOT EXISTS study_subject (
    id          VARCHAR(40)  PRIMARY KEY,
    name        VARCHAR(50)  NOT NULL,
    color       VARCHAR(9)   NOT NULL DEFAULT '#f08a4b',
    goal_min    INT,                                   -- 하루 목표 (분)
    sort        INT          NOT NULL DEFAULT 0,
    active      BOOLEAN      NOT NULL DEFAULT TRUE,
    memo        VARCHAR(200),
    updated_at  BIGINT       NOT NULL,
    deleted     BOOLEAN      NOT NULL DEFAULT FALSE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE IF NOT EXISTS study_word (
    id          VARCHAR(40)  PRIMARY KEY,
    subject     VARCHAR(50)  NOT NULL DEFAULT '일본어',
    word        VARCHAR(100) NOT NULL,                 -- 例: 勉強
    reading     VARCHAR(100),                          -- べんきょう
    meaning     VARCHAR(200) NOT NULL,                 -- 공부
    example     VARCHAR(300),
    right_cnt   INT          NOT NULL DEFAULT 0,
    wrong_cnt   INT          NOT NULL DEFAULT 0,
    last_quiz   BIGINT,
    updated_at  BIGINT       NOT NULL,
    deleted     BOOLEAN      NOT NULL DEFAULT FALSE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

-- ───────── 나의 문장: 문득 떠오른 인생 철학 ─────────
CREATE TABLE IF NOT EXISTS life_quote (
    id          VARCHAR(40)  PRIMARY KEY,
    quote_date  DATE         NOT NULL,
    text        TEXT         NOT NULL,
    tag         VARCHAR(30),
    updated_at  BIGINT       NOT NULL,
    deleted     BOOLEAN      NOT NULL DEFAULT FALSE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE IF NOT EXISTS change_log (                 -- 어디가 수정됐는지 (일주일 지나면 자동 삭제)
    id      BIGINT       AUTO_INCREMENT PRIMARY KEY,
    at      BIGINT       NOT NULL,                     -- 기록한 시각 (ms)
    kind    VARCHAR(40)  NOT NULL,                     -- 표 이름 (money_tx, habit_day …)
    row_id  VARCHAR(60)  NOT NULL,
    action  VARCHAR(10)  NOT NULL,                     -- 추가 · 수정 · 삭제 · 되살림
    detail  TEXT,                                      -- 칸: 이전 → 이후
    INDEX idx_change_log_at (at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

-- ───────── 테스트 기간: 내가 남긴 후기 · 앱이 남긴 사용 기록 ─────────
CREATE TABLE IF NOT EXISTS app_feedback (                -- 좋아요·불편해요·버그·아이디어 (폰에서 적음)
    id          VARCHAR(40)  PRIMARY KEY,
    day         DATE         NOT NULL,
    kind        VARCHAR(10)  NOT NULL,                   -- GOOD · BAD · BUG · IDEA
    screen      VARCHAR(40),                             -- 어느 화면
    text        TEXT         NOT NULL,
    done        BOOLEAN      NOT NULL DEFAULT FALSE,     -- 고쳤음
    updated_at  BIGINT       NOT NULL,
    deleted     BOOLEAN      NOT NULL DEFAULT FALSE,
    INDEX idx_app_feedback_day (day)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE IF NOT EXISTS app_log (                     -- 앱 사용·오류 기록 (60일 지나면 자동 삭제, 금액·내용은 안 남김)
    id      BIGINT       AUTO_INCREMENT PRIMARY KEY,
    at      BIGINT       NOT NULL,
    device  VARCHAR(10)  NOT NULL,                       -- phone · watch · web
    level   VARCHAR(8)   NOT NULL,                       -- info · warn · error
    event   VARCHAR(60)  NOT NULL,
    detail  VARCHAR(500),
    INDEX idx_app_log_at (at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

-- ───── 부채: 달을 넘겨도 이어지는 빚 (12/1: 예전엔 2026 가계부 달마다 따로 적어서 다음 달로 안 넘어감) ─────
CREATE TABLE IF NOT EXISTS money_debt (
    id          VARCHAR(40)  PRIMARY KEY,
    name        VARCHAR(50)  NOT NULL,                 -- 누구에게 빌렸나
    category    VARCHAR(20),                           -- 가족 / 친구 / 은행·대출 / 카드 / 기타
    currency    CHAR(3)      NOT NULL DEFAULT 'JPY',   -- JPY / KRW
    total       BIGINT       NOT NULL DEFAULT 0,       -- 빌린 돈 (처음 금액)
    start_month CHAR(7)      NOT NULL,                 -- 이 달부터 가계부에 보임 (YYYY-MM)
    sort        INT          NOT NULL DEFAULT 0,
    memo        VARCHAR(200),
    updated_at  BIGINT       NOT NULL,
    deleted     BOOLEAN      NOT NULL DEFAULT FALSE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE IF NOT EXISTS money_debt_pay (            -- id = 'YYYY-MM:부채id' · 그 달 갚은 돈
    id          VARCHAR(60)  PRIMARY KEY,
    month       CHAR(7)      NOT NULL,
    debt_id     VARCHAR(40)  NOT NULL,
    amount      BIGINT       NOT NULL DEFAULT 0,
    updated_at  BIGINT       NOT NULL,
    deleted     BOOLEAN      NOT NULL DEFAULT FALSE,
    INDEX idx_debt_pay_month (month)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

-- ───── 2027 양식부터: 사용자가 더한 가계부 항목 (수입·지출 분류 안, 만든 해부터 계속) · id = 항목 코드 'U_…' ─────
CREATE TABLE IF NOT EXISTS money_item (
    id          VARCHAR(40)  PRIMARY KEY,
    year        INT          NOT NULL,
    section     VARCHAR(10)  NOT NULL,                 -- INCOME / EXPENSE
    cat_key     VARCHAR(10)  NOT NULL,                 -- FIXED·VAR·ETC / FX·UTIL·LIFE·GROC·SPEC
    label       VARCHAR(50)  NOT NULL,
    end_year    INT,                                   -- 이 해까지 (비우면 계속 · 지우면 그 전 해까지로)
    sort        INT          NOT NULL DEFAULT 0,
    updated_at  BIGINT       NOT NULL,
    deleted     BOOLEAN      NOT NULL DEFAULT FALSE,
    INDEX idx_money_item_year (year)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
