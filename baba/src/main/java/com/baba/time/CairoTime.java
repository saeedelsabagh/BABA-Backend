package com.baba.time;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;

/**
 * Business timezone for Baba. Invoice timestamps are stored as
 * zone-less {@link LocalDateTime} wall-clock values in Cairo time
 * (the frontend sends Cairo wall time; server-generated defaults
 * must therefore also be Cairo wall time, not the server's zone),
 * and dashboard month/year classification follows Cairo boundaries
 * regardless of the server timezone.
 */
public final class CairoTime {

    public static final ZoneId ZONE = ZoneId.of("Africa/Cairo");

    private CairoTime() {
    }

    public static LocalDateTime now() {
        return LocalDateTime.now(ZONE);
    }

    public static LocalDate today() {
        return LocalDate.now(ZONE);
    }

    public static int currentYear() {
        return today().getYear();
    }
}
