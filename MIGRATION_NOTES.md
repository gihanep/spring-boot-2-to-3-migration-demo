# Migration notes: Spring Boot 2.7 to 3.3, Java 11 to 21

What breaks, why, and the order I would ship it in. Each item points at the file in this repo where you can see the change.

## Breaking changes

### 1. `javax.*` becomes `jakarta.*`
Spring Boot 3 sits on Jakarta EE 10: Spring Framework 6, Hibernate 6, Hibernate Validator 8, Tomcat 10.1. Those libraries only know the `jakarta.*` packages. Oracle handed Java EE to the Eclipse Foundation and the package namespace could not move with it, so the rename is a one-time hard break, not a deprecation.

- Changed here: `Invoice` (`persistence`), `InvoiceRequest` and `InvoiceController` (`validation`), `RequestIdFilter` (`servlet`).
- Symptom if you miss one: compile error, or at runtime a `ClassNotFoundException` or a filter/entity that is silently ignored because the container no longer recognises the annotation.
- The hard part is dependencies. Any library compiled against `javax.*` (older PDF, SOAP, mail, auth or ORM add-ons) needs a Jakarta-compatible release. Find them early with `mvn dependency:tree` and `jdeps`, or the OpenRewrite recipe `org.openrewrite.java.migrate.jakarta.JavaxMigrationToJakarta` for your own code.

### 2. Java 17 is the minimum
Boot 3 / Spring 6 will not start on Java 8 or 11. This demo uses 21. Language and runtime changes that tend to bite older code on the way: strong encapsulation of JDK internals (`--illegal-access` is gone since 17), removed Nashorn and `SecurityManager` use, `Thread.stop`, and agents or bytecode tools that do not support newer class-file versions (old Lombok, ByteBuddy, Mockito, JaCoCo, ASM).

### 3. `WebSecurityConfigurerAdapter` is removed
Spring Security 5.7 deprecated it and 6.0 deleted it. Configuration is now one or more `SecurityFilterChain` beans. Reasons: composition over inheritance, and several chains can coexist without ordering tricks.

```java
// before
public class SecurityConfig extends WebSecurityConfigurerAdapter {
    protected void configure(HttpSecurity http) throws Exception { ... }
}
// after
@Bean SecurityFilterChain securityFilterChain(HttpSecurity http) throws Exception { ... return http.build(); }
```

Related edits in `SecurityConfig`:
- `authorizeRequests()` becomes `authorizeHttpRequests(...)`. This is a different filter (`AuthorizationFilter`), not a rename.
- `antMatchers()` / `mvcMatchers()` / `regexMatchers()` are removed in favour of `requestMatchers()`.
- `.and()` chaining gives way to lambdas: `csrf(AbstractHttpConfigurer::disable)`, `httpBasic(Customizer.withDefaults())`.
- Overriding `userDetailsService()` from the adapter is gone; expose a `UserDetailsService` bean instead.
- `authorizeHttpRequests` applies to every dispatcher type, including the container's ERROR dispatch. If you depend on `/error` for unhandled exceptions, permit it explicitly.

### 4. Error responses: RFC 7807
Spring 6 adds `ProblemDetail` and `ErrorResponse`, and `ResponseEntityExceptionHandler` now produces them. In `ApiExceptionHandler` the hand-built `Map` is replaced by `ProblemDetail` (`type`, `title`, `status`, `detail`, plus an `errors` extension), served as `application/problem+json`.

This is the change most likely to break **clients**, not code: anything parsing `message` or `timestamp` from the old body will see different fields. Ship it behind a versioned API or migrate consumers first. The tests that differ between the two projects are the 404 and validation tests.

If you do not want to change the contract in the same release, keep the old `Map` handler as it is; it still works on Boot 3. Do not combine your own `ResponseEntityExceptionHandler` with `spring.mvc.problemdetails.enabled=true`; pick one.

### 5. Hibernate 5.6 to 6.5
No code changes were needed here because the mapping is explicit (`GenerationType.IDENTITY`, `@Enumerated(STRING)`, explicit column types). What usually does break:
- Default ID generation: `GenerationType.AUTO` and `SEQUENCE` naming and allocation changed. Existing schemas with shared `hibernate_sequence` need explicit `@SequenceGenerator` config.
- Stricter HQL/JPQL parsing, changed implicit join and `Date` / `Instant` / time-zone handling, and removed `@Type` string names.
- Do not set `hibernate.dialect` manually; Hibernate 6 detects it. Run schema validation (`ddl-auto: validate`) against a copy of production data.

### 6. Trailing-slash matching is off
Spring 6 no longer maps `/api/invoices/` to `/api/invoices`. Check any client or gateway that adds a trailing slash. This demo does not exercise it.

### 7. Parameter names need `-parameters`
Spring 6.1 dropped bytecode-based parameter name discovery. `@PathVariable Long id` without an explicit name only works if the class was compiled with `-parameters`. The Boot 3 parent POM enables it; `after-boot3/pom.xml` also sets `<parameters>true</parameters>` so a non-Boot parent cannot silently lose it.

### 8. Build plugins
`after-boot3/pom.xml`: `maven-compiler-plugin` with `<release>21</release>` (use `release`, not `source`/`target`, so the JDK API surface is checked too), `maven-surefire-plugin` and `spring-boot-maven-plugin` from the Boot 3.3 parent. Check any custom plugin versions you pin; old surefire, jacoco and failsafe releases fail on new class files.

### 9. Smaller things worth a grep
Property renames (add `spring-boot-properties-migrator` temporarily), `spring.redis.*` to `spring.data.redis.*`, Actuator and Micrometer tracing changes, removed deprecated Boot 2.x APIs, and `server.max-http-header-size` style properties.

## Safe production upgrade sequence

The point is to change one axis at a time, so a failed rollout has one suspect.

1. **Baseline.** Boot 2.7 latest (2.7.18), all tests green, no deprecation warnings you do not understand. Tag it.
2. **JDK 21 runtime, old bytecode.** Build on JDK 21 with `--release 8` or `--release 11` (`maven.compiler.release`). Nothing in your code changes. Fix tooling that cannot read newer JDKs (Lombok, Mockito/ByteBuddy, JaCoCo, ASM-based agents). This is what `before-boot2` does, and its tests pass on JDK 21.
3. **Test and soak on 21.** Run the full suite, load tests and a staging soak on JDK 21. Look at GC settings, TLS and cipher defaults, container memory limits, and any `--add-opens` flags. Roll to production on JDK 21 while the bytecode is still old; rollback is a config change.
4. **Bump the release.** Raise `release` to 17, then 21, and fix compile and API issues. Still Boot 2.7.
5. **Migrate Boot 2.7 to 3.x.** Dependencies first (list every library that still ships `javax.*`), then the `javax` to `jakarta` rewrite, then Security, then error handling, then Hibernate checks against a copy of production data. Use OpenRewrite (`org.openrewrite.java.spring.boot3.UpgradeSpringBoot_3_3`) for the mechanical part and review the diff by hand.
6. **Release gradually.** Canary or blue/green, watch error rate, p95 latency, and DB pool metrics, keep the previous artifact deployable.

Why this order: steps 2 and 3 separate "the JDK changed" from "the framework changed". If something breaks in step 5, you already know the JDK is not the cause.

---

Maintained by Gihan Pandigamage, Senior Technical Lead. Planning a production Java or Spring Boot upgrade? [Java Legacy System Audit & Upgrade Plan on Upwork](https://www.upwork.com/services/product/development-it-java-legacy-system-audit-upgrade-plan-java-8-to-17-21-spring-boot-3-2129599496047001418).
