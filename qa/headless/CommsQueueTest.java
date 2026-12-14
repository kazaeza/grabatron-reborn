package com.fgol.reborn;

/** Exercises real radio queue, timing and duplicate matching without renderer or sound assets. */
public final class CommsQueueTest {
    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }

    private static void ticks(int ms) {
        for (int i = 0; i < ms; i += 100) CommsDialogUI.update(100);
    }

    public static void main(String[] args) {
        CommsDialogUI.clearAll();
        CommsDialogUI.enqueue(CommsDialogUI.SPEAKER_DALE, "FIRST", "CHATTER", 0, false);
        check(CommsDialogUI.isActive(), "first call starts immediately");
        CommsDialogUI.enqueue(CommsDialogUI.SPEAKER_DALE, "FIRST", "CHATTER", 0, false);
        CommsDialogUI.enqueue(CommsDialogUI.SPEAKER_DALE, "FIRST", "NEW DETAILS", 0, true);
        CommsDialogUI.enqueue(CommsDialogUI.SPEAKER_HALE, "REPLY", "ACK", 0, true);
        ticks(12000);
        check("REPLY".equals(CommsDialogUI.lastLine1()), "story replies play in order, not dropped as duplicate");
        ticks(12000);
        check(!CommsDialogUI.isActiveOrQueued(), "queue drains");
        check("ACK".equals(CommsDialogUI.lastLine2()), "last transmission remains in dossier");
        CommsDialogUI.clearAll();
        check("".equals(CommsDialogUI.lastLine1()), "run reset clears last transmission");
        System.out.println("CommsQueueTest: PASS");
    }
}
