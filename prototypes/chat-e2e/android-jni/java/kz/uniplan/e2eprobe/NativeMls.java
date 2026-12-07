package kz.uniplan.e2eprobe;

/** Synthetic JNI fixture entry point only. It must never be used to send user messages. */
public final class NativeMls {
    static { System.loadLibrary("uniplan_e2e_probe"); }
    private NativeMls() {}
    public static native byte[][] exchange(byte[] left, byte[] right);
}
