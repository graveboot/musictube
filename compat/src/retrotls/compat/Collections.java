package retrotls.compat;

/** The small subset of java.util.Collections that the fork uses. */
public final class Collections
{
    private Collections()
    {
    }

    public static void sort(List list)
    {
        sort(list, null);
    }

    /** Insertion sort: the lists involved are small CA/name collections. */
    public static void sort(List list, Comparator c)
    {
        int n = list.size();
        for (int i = 1; i < n; i++)
        {
            Object key = list.get(i);
            int j = i - 1;
            while (j >= 0 && less(key, list.get(j), c))
            {
                list.set(j + 1, list.get(j));
                j--;
            }
            list.set(j + 1, key);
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

    /** CLDC has no immutable wrappers; returning the same instance is honest. */
    public static Collection unmodifiableCollection(Collection c)
    {
        return c;
    }

    public static List unmodifiableList(List l)
    {
        return l;
    }

    public static Set unmodifiableSet(Set s)
    {
        return s;
    }

    public static Map unmodifiableMap(Map m)
    {
        return m;
    }

    public static final List EMPTY_LIST = new ArrayList(0);
    public static final Set EMPTY_SET = new HashSet();
    public static final Map EMPTY_MAP = new HashMap();

    public static List emptyList()
    {
        return new ArrayList(0);
    }

    public static Set emptySet()
    {
        return new HashSet();
    }

    public static Map emptyMap()
    {
        return new HashMap();
    }

    public static List singletonList(Object o)
    {
        ArrayList l = new ArrayList(1);
        l.add(o);
        return l;
    }

    public static Map synchronizedMap(Map m)
    {
        return m;
    }

    public static List synchronizedList(List l)
    {
        return l;
    }

    public static Set synchronizedSet(Set s)
    {
        return s;
    }

    public static Collection synchronizedCollection(Collection c)
    {
        return c;
    }

    public static void reverse(List l)
    {
        int n = l.size();
        for (int i = 0, j = n - 1; i < j; i++, j--)
        {
            Object a = l.get(i);
            l.set(i, l.get(j));
            l.set(j, a);
        }
    }
}
