# Third-party build inputs

The build script reads these files from `research/artifacts/`. They are **not
committed** because of size and licensing. `cacert.pem` is the only committed
file here.

| File | Purpose |
|---|---|
| `ecj-3.33.0.jar` | Eclipse Java compiler (source/target 1.4) |
| `cldcapi11-2.0.4.jar` | CLDC 1.1 boot classpath for the non-RIM modules |
| `proguard-base-6.2.2.jar` | shrinking (no obfuscation) |
| `bcprov-jdk14-1.86.jar` | BouncyCastle provider |
| `bctls-jdk14-1.86.jar` | BouncyCastle TLS |
| `bcutil-jdk14-1.86.jar` | BouncyCastle utilities |
| `bbsdk-7.1/net_rim_api.jar` | BlackBerry OS 7.1 API (proprietary) |
| `bbsdk-7.1/rapc.jar` | RIM application packager (proprietary) |
| `cacert.pem` | Mozilla CA bundle, converted to `anchors.bin` |

The RIM SDK is proprietary and must be obtained from BlackBerry/RIM. Do not
commit it or the third-party jars.

## Expected layout

```
research/artifacts/
  ecj-3.33.0.jar
  cldcapi11-2.0.4.jar
  proguard-base-6.2.2.jar
  bcprov-jdk14-1.86.jar
  bctls-jdk14-1.86.jar
  bcutil-jdk14-1.86.jar
  cacert.pem
  bbsdk-7.1/
    net_rim_api.jar
    rapc.jar
```

The build also needs a JDK 21 on the host (set `RETROTLS_JDK`). The source level
stays Java 1.4.
