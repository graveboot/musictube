package org.bouncycastle.crypto;

import retrotls.compat.HashSet;
import retrotls.compat.Set;

/**
 * Permissions used when a SecurityManager is configured.
 *
 * CLDC has no SecurityManager and no java.security.Permission, so this is a
 * plain value class. The permission checks it used to participate in are
 * removed from CryptoServicesRegistrar, which is the only consumer.
 */
public class CryptoServicesPermission
{
    public static final String GLOBAL_CONFIG = "globalConfig";
    public static final String THREAD_LOCAL_CONFIG = "threadLocalConfig";
    public static final String DEFAULT_RANDOM = "defaultRandomConfig";
    public static final String CONSTRAINTS = "constraints";

    private final String name;
    private final Set actions = new HashSet();

    public CryptoServicesPermission(String name)
    {
        this.name = name;
        this.actions.add(name);
    }

    public String getName()
    {
        return name;
    }

    public boolean equals(Object obj)
    {
        if (obj instanceof CryptoServicesPermission)
        {
            CryptoServicesPermission other = (CryptoServicesPermission)obj;
            return this.name.equals(other.name);
        }
        return false;
    }

    public int hashCode()
    {
        return name.hashCode();
    }

    public String getActions()
    {
        return name;
    }
}
