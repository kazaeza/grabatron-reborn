package com.fgol.reborn;

import static com.fgol.reborn.RadioRelay.*;

/** No Android SDK or original game files required. */
public final class RadioRelayTest {
    private static final int M = 1 << 16;
    private static int checks;

    private static void check(boolean ok, String name) {
        if (!ok) throw new AssertionError(name);
        checks++;
    }

    private static void saves() {
        check(normalize(0) == 0, "empty save");
        check((normalize(DISCOVERED) & PROGRESS) == 0, "discovery does not occupy slot");
        check(normalize(JAMMER) == (JAMMER | DISCOVERED), "preserve v9 unlock");
        check(normalize(3) == 15, "legacy boarded and wrecked");
        check(normalize(16) == 24, "calibration alone discovers Dale");
        check(normalize(2) == 10, "boarding alone cannot unlock");
        check(normalize(16 | 1) == 25, "wreck and tune still need Dale");
        check(normalize(normalize(TUNED) | BOARDED) == 30, "tune first, no wreck payout");
        check(normalize(normalize(BOARDED) | TUNED) == 30, "board first");
        check(normalize(0x7000) == 0, "unknown flags ignored");
        for (int i = 0; i <= MASK; i++) {
            check(normalize(normalize(i)) == normalize(i), "slot reload is idempotent");
        }
    }

    private static void calibration() {
        RadioRelay r = new RadioRelay();
        check(r.guide(0, 0, 0, 0, true, true) == CARRY, "touching roof gives no credit");
        check(r.guide(0, -8*M+1, 0, 0, true, true) == CARRY, "lift short");
        check(r.guide(0, 0, 0, 0, false, true) == RESEAT, "gentle retry");
        check(r.guide(0, -9*M, 0, 0, false, true) == THROW && !r.sampled(), "throw cannot sample");
        check(r.guide(0, -8*M, 0, 0, true, true) == SAMPLED, "sample at target");
        check(r.guide(0, -9*M, 0, 0, true, true) == CARRY, "no repeated feedback");
        check(r.guide(5*M+1, 0, 0, 0, true, true) == CARRY, "outside socket");
        check(r.guide(-5*M, -3*M, 0, 0, true, true) == TUNE, "lower gently to mount");
        check(r.guide(0, 0, 0, 12*M, false, true) == THROW, "intentional whip remains destructive");
        check(r.guide(0, 0, 0, 0, false, true) == TUNE, "soft release");
        check(r.guide(0, 0, 0, 0, true, false) == CARRY, "cannot tune ruined shack");
        r.startLift();
        check(!r.sampled(), "new attempt");
        r.guide(0,-9*M,0,0,true,true);
        r.reset(0);
        check(!r.sampled(), "Continue never grants in-flight calibration");
    }

    private static void rescue() {
        RadioRelay r = new RadioRelay();
        check(!r.shouldScan(M, true, false), "empty claw");
        check(!r.shouldScan(M, false, true), "mast down");
        check(!r.shouldScan(0, true, true), "paused");
        check(r.shouldScan(1, true, true), "first eligible tick");
        check(!r.shouldScan(M/8-1, true, true), "bounded scan rate");
        check(r.shouldScan(1, true, true), "scan resumes");
        check(!closing(M, 0, M, 0), "receding");
        check(!closing(0, -M, M, 0), "tangential");
        check(!closing(25*M, 25*M, -M, -M), "circle excludes corners");
        check(!closing(Integer.MAX_VALUE, Integer.MAX_VALUE, -M, -M), "remote world");
        check(closing(-30*M, 0, M, 0), "incoming at boundary");
        check(closing(0, 15*M, 0, -100*M), "closing from below");
        r.rescue();
        check(!r.shouldScan(2*M, true, true), "no repeated proc");
        int saved = r.remaining();
        r.reset(saved);
        check(r.remaining() == 22*M, "cooldown survives Continue");
        check(!r.shouldScan(saved-1, true, true), "not recharged early");
        check(r.shouldScan(1, true, true), "exact recharge");
        r.reset(Integer.MAX_VALUE);
        check(r.remaining() == 0, "bad cooldown bounded");
    }

    public static void main(String[] args) {
        saves();
        calibration();
        rescue();
        System.out.println("RadioRelayTest: " + checks + " passed");
    }
}
