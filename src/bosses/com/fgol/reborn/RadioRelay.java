package com.fgol.reborn;

/**
 * 51.9 FM's fixed-point rules, independent of the Android renderer and object pools.
 * Vertical coordinates increase downward. Timers advance only on simulation ticks.
 */
public final class RadioRelay {
    RadioRelay() {}

    static final int WRECKED = 1;
    static final int BOARDED = 2;
    static final int JAMMER = 4;
    static final int DISCOVERED = 8;
    static final int TUNED = 16;
    static final int MASK = WRECKED | BOARDED | JAMMER | DISCOVERED | TUNED;
    static final int PROGRESS = MASK & ~DISCOVERED;

    static final int LIFT = 8 << 16;
    static final int SOCKET_RADIUS = 5 << 16;
    static final int RESCUE_DURATION = 3 << 16;
    static final int RESCUE_COOLDOWN = 24 << 16;
    static final int THREAT_RADIUS = 30 << 16;

    private boolean sampled;
    private int cooldown;
    private int scanDelay;

    static int normalize(int mask) {
        mask &= MASK;
        // Never revoke an existing v9 jammer, even if an old slot only kept that bit.
        if ((mask & BOARDED) != 0 && (mask & (WRECKED | TUNED)) != 0) mask |= JAMMER;
        if ((mask & PROGRESS) != 0) mask |= DISCOVERED;
        return mask;
    }

    void reset(int remaining) {
        sampled = false;
        scanDelay = 0;
        cooldown = remaining >= 0 && remaining <= RESCUE_COOLDOWN ? remaining : 0;
    }

    int remaining() {
        return cooldown;
    }

    void startLift() {
        sampled = false;
    }

    boolean sampled() {
        return sampled;
    }

    static final int CARRY = 0;
    static final int SAMPLED = 1;
    static final int TUNE = 2;
    static final int RESEAT = 3;
    static final int THROW = 4;

    // Only the claw can sample Meridian's carrier. Guide it back on the cable or
    // release softly into the socket. A free throw remains the original EMP.
    int guide(int dx, int dy, int vx, int vy, boolean held, boolean intact) {
        if (!intact) return held ? CARRY : THROW;
        if (held && !sampled && dy <= -LIFT) {
            sampled = true;
            return SAMPLED;
        }
        boolean inSocket = dx >= -SOCKET_RADIUS && dx <= SOCKET_RADIUS
                && dy >= -(3 << 16) && dy <= (2 << 16);
        final int limit = 12 << 16;
        boolean gentle = vx > -limit && vx < limit && vy > -limit && vy < limit;
        if (inSocket && ((held && sampled) || (!held && gentle))) {
            return sampled ? TUNE : RESEAT;
        }
        return held ? CARRY : THROW;
    }

    boolean shouldScan(int dt, boolean linked, boolean carrying) {
        if (dt <= 0) return false;
        cooldown = Math.max(0, cooldown - dt);
        scanDelay = Math.max(0, scanDelay - dt);
        if (!linked || !carrying || cooldown != 0 || scanDelay != 0) return false;
        scanDelay = 1 << 13; // at most eight object-list scans per second
        return true;
    }

    // A passing, receding, or distant missile must not spend the player's rescue.
    public static boolean closing(int dx, int dy, int vx, int vy) {
        if (dx < -THREAT_RADIUS || dx > THREAT_RADIUS || dy < -THREAT_RADIUS || dy > THREAT_RADIUS)
            return false;
        return (long) dx * dx + (long) dy * dy <= (long) THREAT_RADIUS * THREAT_RADIUS
                && (long) dx * vx + (long) dy * vy < 0;
    }

    void rescue() {
        cooldown = RESCUE_COOLDOWN;
    }
}
