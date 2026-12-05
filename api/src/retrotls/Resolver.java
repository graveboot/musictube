package retrotls;

/**
 * Optional name resolution, so an application can use a DNS server of the
 * user's choice (Pi-hole, AdGuard, its own) or DNS-over-HTTPS instead of the
 * platform resolver (which measured ~12.8 s per new hostname on the 9720).
 *
 * Security: the result is used ONLY as the address to dial. SNI and
 * certificate/hostname validation always use the original hostname, so a
 * forged or poisoned answer can make a connection fail but can never make a
 * wrong server pass validation.
 */
public interface Resolver
{
    /**
     * @param host a DNS hostname (never an IP literal; those are dialled directly)
     * @return an IPv4 literal to connect to
     * @throws RetroException DNS_FAILURE when the name cannot be resolved
     */
    String resolve(String host) throws RetroException;
}
