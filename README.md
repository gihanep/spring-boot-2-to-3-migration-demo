# Spring Boot 2.7 to 3.3 migration demo

The same small invoice REST service twice: once on Spring Boot 2.7.18, once migrated to Spring Boot 3.3.5 on Java 21. Both have the same endpoints and the same 11 integration tests, so you can diff the two folders and see exactly what a Boot 2 to 3 upgrade touches.

```
before-boot2/   Spring Boot 2.7.18, bytecode target Java 11 (--release 11), javax.*
after-boot3/    Spring Boot 3.3.5, Java 21 (--release 21), jakarta.*
MIGRATION_NOTES.md   every breaking change, why it breaks, and a safe rollout order
```

## The service

An in-memory invoice API (H2 + Spring Data JPA) with HTTP Basic security.

| Method | Path | Access |
|---|---|---|
| GET | `/api/ping` | public |
| GET | `/api/invoices`, `/api/invoices/{id}` | USER or ADMIN |
| POST | `/api/invoices` | USER or ADMIN, request body validated |
| DELETE | `/api/invoices/{id}` | ADMIN only |

It also has a `OncePerRequestFilter` that echoes or generates an `X-Request-Id` header. Demo users: `user` / `password` and `admin` / `admin-password`. These are for the demo only.

## What changed

| Area | Boot 2.7 (`before-boot2`) | Boot 3.3 (`after-boot3`) |
|---|---|---|
| Java | 11 bytecode (`<release>11</release>`) | 21 (`<release>21</release>`) |
| Persistence / validation / servlet | `javax.persistence`, `javax.validation`, `javax.servlet` | `jakarta.persistence`, `jakarta.validation`, `jakarta.servlet` |
| Security config | `extends WebSecurityConfigurerAdapter`, `configure(HttpSecurity)` | `SecurityFilterChain` bean |
| Request rules | `authorizeRequests()` + `antMatchers()` + `.and()` chains | `authorizeHttpRequests(...)` + `requestMatchers()`, lambda DSL |
| UserDetailsService | `@Override` of the adapter method | plain `@Bean` |
| Error bodies | hand-rolled `Map` (`timestamp`, `status`, `message`) | RFC 7807 `ProblemDetail`, `application/problem+json` |
| Hibernate | 5.6 | 6.5 |
| Spring Framework | 5.3 | 6.1 |
| Tomcat | 9 | 10.1 |
| Compiler plugin | `release` 11 | `release` 21, `-parameters` |

The business code (entity fields, repository, controller logic, filter logic) is unchanged apart from imports. Details and the reasons are in [MIGRATION_NOTES.md](MIGRATION_NOTES.md).

## Run the tests

You need JDK 21 and Maven 3.9+. Both projects build and test on JDK 21.

```bash
# Spring Boot 3.3.5 / Java 21
cd after-boot3
mvn test

# Spring Boot 2.7.18 / Java 11 bytecode (built on the same JDK 21)
cd ../before-boot2
mvn test
```

Each run executes 11 tests in `InvoiceApiIntegrationTest` (`@SpringBootTest` + `MockMvc`): public and protected endpoints, wrong password, role check on DELETE, create and fetch, 404, Bean Validation errors, and the request-id filter on both accepted and rejected requests. The only assertions that differ between the two projects are the error body shape.

To run an app: `mvn spring-boot:run`, then `curl -u user:password localhost:8080/api/invoices`.

## Scope

This demo covers the parts of the upgrade that fail at compile time or at startup. It does not cover your build pipeline, container images, third-party libraries that still ship `javax.*`, or database-specific Hibernate 6 behaviour. Those are where real upgrades spend their time; the notes list what to check.

## License

MIT, see [LICENSE](LICENSE).

---

Maintained by Gihan Pandigamage, Senior Technical Lead. Planning a production Java or Spring Boot upgrade? [Java Legacy System Audit & Upgrade Plan on Upwork](https://www.upwork.com/services/product/development-it-java-legacy-system-audit-upgrade-plan-java-8-to-17-21-spring-boot-3-2129599496047001418).
