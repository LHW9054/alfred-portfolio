package com.alfred.common;

import org.junit.jupiter.api.Test;
import org.springframework.core.io.ClassPathResource;
import org.springframework.core.io.support.PropertiesLoaderUtils;

import static org.junit.jupiter.api.Assertions.assertTrue;

/** 가계부 폴더 이름이 깨지면 폰 백업에서 폴더가 조용히 빠지고, 저장 버튼이 엉뚱한 폴더를 만든다 (12/8) */
class LedgerDirTest {
    @Test
    void 한글_폴더_이름이_그대로_읽힘() throws Exception {
        var p = PropertiesLoaderUtils.loadProperties(new ClassPathResource("application.properties"));
        assertTrue(p.getProperty("alfred.ledger-dir").endsWith("/Desktop/가계부"));
        assertTrue(p.getProperty("alfred.body-dir").endsWith("/Desktop/몸관리"));
    }
}
