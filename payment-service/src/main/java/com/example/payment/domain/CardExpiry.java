package com.example.payment.domain;

import java.time.Instant;
import java.time.YearMonth;
import java.time.ZoneOffset;

public final class CardExpiry {

    private CardExpiry() {
    }

    public static boolean isExpired(int expMonth, int expYear, Instant now) {
        if (expMonth < 1 || expMonth > 12 || expYear < 2000) {
            return true;
        }
        YearMonth current = YearMonth.from(now.atZone(ZoneOffset.UTC));
        return YearMonth.of(expYear, expMonth).isBefore(current);
    }
}
