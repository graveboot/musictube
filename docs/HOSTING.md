# Hosting MusicTube for BBOS OTA

## The hard constraint

The BlackBerry OS 7.1 native browser effectively supports **TLS 1.0** and an old
trust store. Modern HTTPS hosts fail with:

```
Unable to connect using the current security settings
```

Do **not** put this download behind HTTPS enforcement. The phone needs:

- plain **HTTP**
- a stable directory containing `MusicTube.jad` and every sibling COD
- correct MIME types
- no redirect from HTTP to HTTPS

## Required MIME types

```
.jad  text/vnd.sun.j2me.app-descriptor
.cod  application/vnd.rim.cod
```

If `.jad` is served as `text/plain` or `application/octet-stream`, the browser
may display it instead of launching the installer. If a `.cod` is served
incorrectly, installation fails.

## Files

Publish these together, unchanged:

```
MusicTube.jad
MusicTube.cod
MusicTube-1.cod â€¦ MusicTube-11.cod
```

They are parts of one app, not alternatives. The JAD contains the size and
SHA-1 of each sibling. `MusicTube-0.31-http-hosting.zip` contains them plus an
`index.html` and Apache `.htaccess`.

## Working host: Surge.sh

The live install page is:

```
http://musictube.surge.sh/
```

Direct JAD:

```
http://musictube.surge.sh/MusicTube.jad
```

Surge serves it over plain HTTP, and `mime-db` maps the file extensions
correctly:

```
.jad -> text/vnd.sun.j2me.app-descriptor
.cod -> application/vnd.rim.cod
```

New `*.surge.sh` domains start with HTTPS forced. Pin HTTP once:

```powershell
surge musictube.surge.sh config --force http
```

Deploy from `surge-deploy/`:

```powershell
surge ./surge-deploy musictube.surge.sh
surge musictube.surge.sh config --force http
```

Thank you to **Surge.sh** for the free static hosting.

## Options that work

### AWS S3 static website (managed, HTTP)

1. Create a bucket and enable **Static website hosting**.
2. Upload all files under `musictube/`.
3. Set public-read access and per-object `Content-Type`:
   - `.jad` â†’ `text/vnd.sun.j2me.app-descriptor`
   - `.cod` â†’ `application/vnd.rim.cod`
4. Use the **website endpoint**, not the REST endpoint:

```
http://BUCKET.s3-website-REGION.amazonaws.com/musictube/MusicTube.jad
```

5. Do not put CloudFront/HTTPS in front for BBOS.

### Free Apache host (InfinityFree / Byet / similar)

1. Create a free subdomain.
2. Upload the `musictube/` folder into `htdocs/`.
3. Keep `.htaccess` in that folder with:

```apache
AddType text/vnd.sun.j2me.app-descriptor .jad
AddType application/vnd.rim.cod .cod
```

4. Do not enable "force HTTPS".
5. Open:

```
http://YOUR-SUBDOMAIN/musictube/MusicTube.jad
```

### VPS with nginx over HTTP

```nginx
server {
    listen 80;
    server_name dl.example.com;
    root /var/www/musictube;
}
```

Put the `musictube/` folder under `/var/www/musictube/`. Do not add a 301 to
HTTPS.

URL: `http://dl.example.com/musictube/MusicTube.jad`.

## Options that do not work

| Host | Why |
|---|---|
| GitHub Pages (`*.github.io`) | HTTPS-only / redirects HTTP |
| Cloudflare Workers (`*.workers.dev`) | HTTPS-only / redirects HTTP |
| Cloudflare Pages (`*.pages.dev`) | HTTPS-only |
| Cloudflare Tunnel (`trycloudflare.com`) | HTTPS-only |
| qurl.sh / temp.sh / 0x0.st / filebin | HTTP 301 to HTTPS; single files; expiring |
| GitHub release assets | redirect to `release-assets.githubusercontent.com`, `application/octet-stream`, relative COD URLs break |

## Cloudflare Workers

A Worker can serve the files with exact MIME types, but only on a **custom
domain** where Cloudflare is allowed to serve HTTP:

- `workers.dev` URL: **does not work**
- custom domain + **Always Use HTTPS OFF** + no HSTS: **works**
- custom domain + HTTPS enforced: **does not work**

A Worker on a custom domain is a valid permanent option if a domain is
available. Use R2/KV for the JAD/CODs, not Worker source embedding.

## Verify

```bash
curl -sI http://HOST/musictube/MusicTube.jad
# HTTP/1.1 200
# Content-Type: text/vnd.sun.j2me.app-descriptor

curl -sI http://HOST/musictube/MusicTube.cod
# HTTP/1.1 200
# Content-Type: application/vnd.rim.cod
```

Then open the JAD URL on the 9720â€™s native browser. The installer downloads all
siblings automatically.

