package retrotls.compat;

/**
 * The java.util.Arrays operations the fork uses.
 *
 * Named JavaArrays, not Arrays, because Bouncy Castle has its own
 * org.bouncycastle.util.Arrays and a simple-name collision made overload
 * resolution pick the wrong type.
 */
public final class JavaArrays
{
    private JavaArrays()
    {
    }

    // ---- copyOf ----
    public static Object[] copyOf(Object[] a, int n)
    {
        Object[] out = new Object[n];
        System.arraycopy(a, 0, out, 0, Math.min(a.length, n));
        return out;
    }

    public static byte[] copyOf(byte[] a, int n)
    {
        byte[] out = new byte[n];
        System.arraycopy(a, 0, out, 0, Math.min(a.length, n));
        return out;
    }

    public static int[] copyOf(int[] a, int n)
    {
        int[] out = new int[n];
        System.arraycopy(a, 0, out, 0, Math.min(a.length, n));
        return out;
    }

    public static long[] copyOf(long[] a, int n)
    {
        long[] out = new long[n];
        System.arraycopy(a, 0, out, 0, Math.min(a.length, n));
        return out;
    }

    public static short[] copyOf(short[] a, int n)
    {
        short[] out = new short[n];
        System.arraycopy(a, 0, out, 0, Math.min(a.length, n));
        return out;
    }

    public static char[] copyOf(char[] a, int n)
    {
        char[] out = new char[n];
        System.arraycopy(a, 0, out, 0, Math.min(a.length, n));
        return out;
    }

    public static boolean[] copyOf(boolean[] a, int n)
    {
        boolean[] out = new boolean[n];
        System.arraycopy(a, 0, out, 0, Math.min(a.length, n));
        return out;
    }

    public static float[] copyOf(float[] a, int n)
    {
        float[] out = new float[n];
        System.arraycopy(a, 0, out, 0, Math.min(a.length, n));
        return out;
    }

    public static double[] copyOf(double[] a, int n)
    {
        double[] out = new double[n];
        System.arraycopy(a, 0, out, 0, Math.min(a.length, n));
        return out;
    }

    // ---- copyOfRange ----
    public static byte[] copyOfRange(byte[] a, int from, int to)
    {
        byte[] out = new byte[to - from];
        System.arraycopy(a, from, out, 0, Math.min(a.length - from, out.length));
        return out;
    }

    public static int[] copyOfRange(int[] a, int from, int to)
    {
        int[] out = new int[to - from];
        System.arraycopy(a, from, out, 0, Math.min(a.length - from, out.length));
        return out;
    }

    // ---- fill ----
    public static void fill(byte[] a, byte v)
    {
        for (int i = 0; i < a.length; i++) a[i] = v;
    }

    public static void fill(int[] a, int v)
    {
        for (int i = 0; i < a.length; i++) a[i] = v;
    }

    public static void fill(long[] a, long v)
    {
        for (int i = 0; i < a.length; i++) a[i] = v;
    }

    public static void fill(short[] a, short v)
    {
        for (int i = 0; i < a.length; i++) a[i] = v;
    }

    public static void fill(char[] a, char v)
    {
        for (int i = 0; i < a.length; i++) a[i] = v;
    }

    public static void fill(boolean[] a, boolean v)
    {
        for (int i = 0; i < a.length; i++) a[i] = v;
    }

    public static void fill(float[] a, float v)
    {
        for (int i = 0; i < a.length; i++) a[i] = v;
    }

    public static void fill(double[] a, double v)
    {
        for (int i = 0; i < a.length; i++) a[i] = v;
    }

    public static void fill(Object[] a, Object v)
    {
        for (int i = 0; i < a.length; i++) a[i] = v;
    }

    // ---- equals ----
    public static boolean equals(byte[] a, byte[] b)
    {
        if (a == b) return true;
        if (a == null || b == null || a.length != b.length) return false;
        for (int i = 0; i < a.length; i++) if (a[i] != b[i]) return false;
        return true;
    }

    public static boolean equals(int[] a, int[] b)
    {
        if (a == b) return true;
        if (a == null || b == null || a.length != b.length) return false;
        for (int i = 0; i < a.length; i++) if (a[i] != b[i]) return false;
        return true;
    }

    public static boolean equals(long[] a, long[] b)
    {
        if (a == b) return true;
        if (a == null || b == null || a.length != b.length) return false;
        for (int i = 0; i < a.length; i++) if (a[i] != b[i]) return false;
        return true;
    }

    public static boolean equals(short[] a, short[] b)
    {
        if (a == b) return true;
        if (a == null || b == null || a.length != b.length) return false;
        for (int i = 0; i < a.length; i++) if (a[i] != b[i]) return false;
        return true;
    }

    public static boolean equals(char[] a, char[] b)
    {
        if (a == b) return true;
        if (a == null || b == null || a.length != b.length) return false;
        for (int i = 0; i < a.length; i++) if (a[i] != b[i]) return false;
        return true;
    }

    public static boolean equals(boolean[] a, boolean[] b)
    {
        if (a == b) return true;
        if (a == null || b == null || a.length != b.length) return false;
        for (int i = 0; i < a.length; i++) if (a[i] != b[i]) return false;
        return true;
    }

    public static boolean equals(Object[] a, Object[] b)
    {
        if (a == b) return true;
        if (a == null || b == null || a.length != b.length) return false;
        for (int i = 0; i < a.length; i++)
        {
            Object x = a[i];
            Object y = b[i];
            if (x == null ? y != null : !x.equals(y)) return false;
        }
        return true;
    }

    public static int hashCode(byte[] a)
    {
        if (a == null)
        {
            return 0;
        }
        int h = 1;
        for (int i = 0; i < a.length; i++)
        {
            h = 31 * h + a[i];
        }
        return h;
    }

    // ---- sort ----
    public static void sort(byte[] a)
    {
        sortBytes(a);
    }

    public static void sort(int[] a)
    {
        sortInts(a);
    }

    public static void sort(long[] a)
    {
        sortLongs(a);
    }

    public static void sort(short[] a)
    {
        sortShorts(a);
    }

    public static void sort(Object[] a)
    {
        sortObjects(a, null);
    }

    public static void sort(Object[] a, Comparator c)
    {
        sortObjects(a, c);
    }

    private static void sortBytes(byte[] a)
    {
        for (int i = 1; i < a.length; i++)
        {
            byte k = a[i];
            int j = i - 1;
            while (j >= 0 && a[j] > k)
            {
                a[j + 1] = a[j];
                j--;
            }
            a[j + 1] = k;
        }
    }

    private static void sortInts(int[] a)
    {
        for (int i = 1; i < a.length; i++)
        {
            int k = a[i];
            int j = i - 1;
            while (j >= 0 && a[j] > k)
            {
                a[j + 1] = a[j];
                j--;
            }
            a[j + 1] = k;
        }
    }

    private static void sortLongs(long[] a)
    {
        for (int i = 1; i < a.length; i++)
        {
            long k = a[i];
            int j = i - 1;
            while (j >= 0 && a[j] > k)
            {
                a[j + 1] = a[j];
                j--;
            }
            a[j + 1] = k;
        }
    }

    private static void sortShorts(short[] a)
    {
        for (int i = 1; i < a.length; i++)
        {
            short k = a[i];
            int j = i - 1;
            while (j >= 0 && a[j] > k)
            {
                a[j + 1] = a[j];
                j--;
            }
            a[j + 1] = k;
        }
    }

    private static void sortObjects(Object[] a, Comparator c)
    {
        for (int i = 1; i < a.length; i++)
        {
            Object k = a[i];
            int j = i - 1;
            while (j >= 0 && less(k, a[j], c))
            {
                a[j + 1] = a[j];
                j--;
            }
            a[j + 1] = k;
        }
    }

    private static boolean less(Object a, Object b, Comparator c)
    {
        if (c != null)
        {
            return c.compare(a, b) < 0;
        }
        return ((Comparable)a).compareTo(b) < 0;
    }

    public static void fill(byte[] a, int from, int to, byte v)
    {
        for (int i = from; i < to; i++) a[i] = v;
    }

    public static void fill(int[] a, int from, int to, int v)
    {
        for (int i = from; i < to; i++) a[i] = v;
    }

    public static void fill(long[] a, int from, int to, long v)
    {
        for (int i = from; i < to; i++) a[i] = v;
    }

    public static void fill(short[] a, int from, int to, short v)
    {
        for (int i = from; i < to; i++) a[i] = v;
    }

    public static void fill(char[] a, int from, int to, char v)
    {
        for (int i = from; i < to; i++) a[i] = v;
    }

    public static void fill(boolean[] a, int from, int to, boolean v)
    {
        for (int i = from; i < to; i++) a[i] = v;
    }

    public static void fill(float[] a, int from, int to, float v)
    {
        for (int i = from; i < to; i++) a[i] = v;
    }

    public static void fill(double[] a, int from, int to, double v)
    {
        for (int i = from; i < to; i++) a[i] = v;
    }

    public static void fill(Object[] a, int from, int to, Object v)
    {
        for (int i = from; i < to; i++) a[i] = v;
    }
}
