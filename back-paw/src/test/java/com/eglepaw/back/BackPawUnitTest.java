package com.eglepaw.back;

import com.eglepaw.back.common.JwtUtil;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

class BackPawUnitTest {

    @Test
    void jwtRoundTrip() {
        JwtUtil jwtUtil = new JwtUtil("unit-test-secret-0123456789-0123456789", 1);
        String token = jwtUtil.issue("admin", 1L);
        assertEquals("admin", jwtUtil.parse(token));
        assertNull(jwtUtil.parse(token + "broken"));
        assertNull(jwtUtil.parse("not-a-jwt"));
    }
}
