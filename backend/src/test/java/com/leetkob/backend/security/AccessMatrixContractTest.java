package com.leetkob.backend.security;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.request;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.leetkob.backend.TestcontainersConfiguration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;

/**
 * IDOR and BFLA matrix (T132): every endpoint called without a token, with the wrong role, by
 * somebody of another class, by another student of the same class, and with an id that is unknown,
 * malformed or taken from another class. The expected answers come from docs/contract/. A new
 * endpoint without a row fails {@link #everyEndpointHasItsRow}.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class AccessMatrixContractTest {

  private static final UUID ADMIN = id(1);
  private static final UUID TA = id(2);
  private static final UUID OTHER_TA = id(3);
  private static final UUID STUDENT = id(4);
  private static final UUID CLASSMATE = id(5);
  private static final UUID OUTSIDER = id(6);
  private static final UUID CLASS = id(10);
  private static final UUID OTHER_CLASS = id(11);

  /** Labs of CLASS: accepting, past the deadline, published; then a published one elsewhere. */
  private static final UUID OPEN = id(20);

  private static final UUID ENDED = id(21);
  private static final UUID PUBLISHED = id(22);
  private static final UUID OTHER_LAB = id(23);

  /** A lab of CLASS that opens tomorrow. */
  private static final UUID UPCOMING = id(24);

  /** One submission each: by STUDENT in ENDED and PUBLISHED, by OUTSIDER in OTHER_LAB. */
  private static final UUID IN_ENDED = id(31);

  private static final UUID IN_PUBLISHED = id(32);
  private static final UUID IN_OTHER_LAB = id(33);
  private static final UUID APPEAL = id(42);
  private static final UUID OTHER_APPEAL = id(43);
  private static final UUID UNKNOWN = id(99);

  private static final Map<UUID, String> ROLES =
      Map.of(
          ADMIN, "ADMIN", TA, "TA", OTHER_TA, "TA", STUDENT, "STUDENT", CLASSMATE, "STUDENT",
          OUTSIDER, "STUDENT");

  /** Endpoints that answer without a token. */
  private static final Set<String> PUBLIC = Set.of("POST /auth/login", "GET /version");

  private static final String LAB_BODY =
      """
      {"title":"New","statementMd":"Read.","opensAt":"2026-01-01T00:00:00Z",
       "dueAt":"2026-01-02T00:00:00Z","tests":[{"input":"1","expectedOutput":"1"}]}
      """;
  private static final String REVIEW_BODY =
      """
      {"decision":"accept","finalVerdict":"violation","reason":"Seen",
       "evidence":[{"line":1,"text":"sort(a);"}]}
      """;

  @Autowired private JdbcClient jdbc;
  @Autowired private MockMvc mvc;

  @Autowired
  @Qualifier("requestMappingHandlerMapping")
  private RequestMappingHandlerMapping mappings;

  /** One endpoint with the ids and the caller that make it succeed, then who must be refused. */
  private static final class Endpoint {
    final String name;
    final String body;
    final Map<String, Object> ids = new LinkedHashMap<>();
    final List<Case> cases = new ArrayList<>();
    int success;
    UUID owner;

    Endpoint(String name, String body) {
      this.name = name;
      this.body = body;
    }

    Endpoint at(String variable, Object value) {
      ids.put(variable, value);
      return this;
    }

    /** {@code caller} succeeds; roles outside {@code roles} get 403 {@code type}. */
    Endpoint allows(UUID caller, int status, String type, String... roles) {
      owner = caller;
      success = status;
      cases.add(new Case(this, "no token", null, Map.of(), 401, "unauthenticated"));
      Map<String, UUID> byRole = Map.of("ADMIN", ADMIN, "TA", TA, "STUDENT", STUDENT);
      byRole.forEach((role, user) -> {
        if (!List.of(roles).contains(role)) {
          cases.add(new Case(this, "role " + role, user, Map.of(), 403, type));
        }
      });
      for (String variable : ids.keySet()) {
        if (ids.get(variable) instanceof UUID) {
          cases.add(
              new Case(
                  this,
                  "malformed " + variable,
                  caller,
                  Map.of(variable, "not-a-uuid"),
                  400,
                  "invalid-request"));
        }
      }
      return this;
    }

    Endpoint refuses(String who, UUID caller, String type) {
      cases.add(new Case(this, who, caller, Map.of(), 404, type));
      return this;
    }

    /** The owner asks for an id that does not exist, then for one that exists elsewhere. */
    Endpoint hides(String variable, String type, Object foreign) {
      Object missing = ids.get(variable) instanceof UUID ? UNKNOWN : "C99";
      cases.add(new Case(this, "unknown " + variable, owner, Map.of(variable, missing), 404, type));
      if (foreign != null) {
        cases.add(
            new Case(this, "foreign " + variable, owner, Map.of(variable, foreign), 404, type));
      }
      return this;
    }

    @Override
    public String toString() {
      return name;
    }
  }

  private record Case(
      Endpoint endpoint, String who, UUID caller, Map<String, ?> ids, int status, String type) {
    @Override
    public String toString() {
      return endpoint.name + ", " + who + ": " + status + " " + type;
    }
  }

  private static List<Endpoint> endpoints() {
    String denied = "class-access-denied";
    String role = "forbidden-role";
    List<Endpoint> all = new ArrayList<>();

    // classes.md, admin-users.md
    all.add(endpoint("POST /classes", "{\"name\":\"New\"}").allows(ADMIN, 201, denied, "ADMIN"));
    all.add(endpoint("GET /classes", null).allows(STUDENT, 200, denied, "ADMIN", "TA", "STUDENT"));
    all.add(
        endpoint("POST /classes/join", "{\"inviteCode\":\"" + "a".repeat(32) + "\"}")
            .allows(STUDENT, 200, denied, "STUDENT"));
    all.add(endpoint("GET /admin/tas", null).allows(ADMIN, 200, denied, "ADMIN"));
    all.add(endpoint("GET /admin/classes", null).allows(ADMIN, 200, denied, "ADMIN"));
    all.add(
        endpoint(
                "POST /admin/users",
                "{\"email\":\"new@example.test\",\"displayName\":\"New\",\"role\":\"TA\"}")
            .allows(ADMIN, 201, denied, "ADMIN"));
    // passwords.md, admin-users.md 1.1.0. The test accounts have no password: an owner who gets
    // past the access check is told that the current one is wrong.
    all.add(
        endpoint(
                "POST /auth/password",
                "{\"currentPassword\":\"wrong\",\"newPassword\":\"long enough\"}")
            .allows(STUDENT, 400, denied, "ADMIN", "TA", "STUDENT"));
    all.add(
        endpoint("POST /admin/users/{userId}/password-reset", null)
            .at("userId", TA)
            .allows(ADMIN, 200, denied, "ADMIN")
            .hides("userId", "user-not-found", ADMIN));
    all.add(
        endpoint("GET /classes/{classId}", null)
            .at("classId", CLASS)
            .allows(STUDENT, 200, denied, "ADMIN", "TA", "STUDENT")
            .refuses("TA of another class", OTHER_TA, "class-not-found")
            .refuses("student of another class", OUTSIDER, "class-not-found")
            .hides("classId", "class-not-found", OTHER_CLASS));
    all.add(
        endpoint("GET /classes/{classId}/members", null)
            .at("classId", CLASS)
            .allows(TA, 200, denied, "ADMIN", "TA")
            .refuses("TA of another class", OTHER_TA, "class-not-found")
            .hides("classId", "class-not-found", OTHER_CLASS));
    all.add(
        endpoint("POST /classes/{classId}/tas", "{\"userId\":\"" + OTHER_TA + "\"}")
            .at("classId", CLASS)
            .allows(ADMIN, 204, denied, "ADMIN")
            .hides("classId", "class-not-found", null));
    all.add(
        endpoint("GET /admin/classes/{classId}/members", null)
            .at("classId", CLASS)
            .allows(ADMIN, 200, denied, "ADMIN")
            .hides("classId", "class-not-found", null));
    all.add(
        endpoint("DELETE /admin/classes/{classId}/tas/{userId}", null)
            .at("classId", CLASS)
            .at("userId", TA)
            .allows(ADMIN, 204, denied, "ADMIN")
            .hides("classId", "class-not-found", null));
    all.add(
        endpoint("DELETE /admin/classes/{classId}/students/{userId}", null)
            .at("classId", CLASS)
            .at("userId", CLASSMATE)
            .allows(ADMIN, 204, denied, "ADMIN")
            .hides("classId", "class-not-found", null));

    // lab-authoring.md
    all.add(
        endpoint("POST /classes/{classId}/labs", LAB_BODY)
            .at("classId", CLASS)
            .allows(TA, 201, role, "TA")
            .refuses("TA of another class", OTHER_TA, "class-not-found")
            .hides("classId", "class-not-found", OTHER_CLASS));
    all.add(
        endpoint("GET /classes/{classId}/labs", null)
            .at("classId", CLASS)
            .allows(TA, 200, role, "TA")
            .refuses("TA of another class", OTHER_TA, "class-not-found")
            .hides("classId", "class-not-found", OTHER_CLASS));
    all.add(
        endpoint("GET /labs/{labId}", null)
            .at("labId", ENDED)
            .allows(STUDENT, 200, role, "TA", "STUDENT")
            .refuses("TA of another class", OTHER_TA, "lab-not-found")
            .refuses("student of another class", OUTSIDER, "lab-not-found")
            .hides("labId", "lab-not-found", OTHER_LAB));

    // constraint-edits.md
    all.add(
        endpoint(
                "POST /labs/{labId}/constraints",
                "{\"code\":\"C3\",\"text\":\"New\",\"deduction\":1}")
            .at("labId", UPCOMING)
            .allows(TA, 201, role, "TA")
            .refuses("TA of another class", OTHER_TA, "lab-not-found")
            .hides("labId", "lab-not-found", OTHER_LAB));
    all.add(
        endpoint(
                "PUT /labs/{labId}/constraints/{constraintCode}",
                "{\"text\":\"Clearer\",\"deduction\":2}")
            .at("labId", ENDED)
            .at("constraintCode", "C1")
            .allows(TA, 200, role, "TA")
            .refuses("TA of another class", OTHER_TA, "lab-not-found")
            .hides("labId", "lab-not-found", OTHER_LAB)
            .hides("constraintCode", "constraint-not-found", null));
    all.add(
        endpoint("DELETE /labs/{labId}/constraints/{constraintCode}", null)
            .at("labId", ENDED)
            .at("constraintCode", "C1")
            .allows(TA, 204, role, "TA")
            .refuses("TA of another class", OTHER_TA, "lab-not-found")
            .hides("labId", "lab-not-found", OTHER_LAB)
            .hides("constraintCode", "constraint-not-found", null));
    all.add(
        endpoint("GET /labs/{labId}/constraint-edits", null)
            .at("labId", ENDED)
            .allows(STUDENT, 200, role, "TA", "STUDENT")
            .refuses("TA of another class", OTHER_TA, "lab-not-found")
            .refuses("student of another class", OUTSIDER, "lab-not-found")
            .hides("labId", "lab-not-found", OTHER_LAB));

    // post-labs-submissions.md, get-student-judge-status.md
    all.add(endpoint("GET /student/labs", null).allows(STUDENT, 200, role, "STUDENT"));
    all.add(
        endpoint("POST /labs/{labId}/submissions", "{\"code\":\"int main() {}\"}")
            .at("labId", OPEN)
            .allows(STUDENT, 201, role, "STUDENT")
            .refuses("student of another class", OUTSIDER, "lab-not-found")
            .hides("labId", "lab-not-found", OTHER_LAB));
    for (String path : List.of("", "/events")) {
      all.add(
          endpoint("GET /labs/{labId}/submissions/{submissionId}" + path, null)
              .at("labId", ENDED)
              .at("submissionId", IN_ENDED)
              .allows(STUDENT, 200, role, "STUDENT")
              .refuses("another student of the class", CLASSMATE, "submission-not-found")
              .refuses("student of another class", OUTSIDER, "submission-not-found")
              .hides("labId", "submission-not-found", PUBLISHED)
              .hides("submissionId", "submission-not-found", IN_OTHER_LAB));
    }

    // get-submission-source.md, get-review-queue.md, get-lab-model-usage.md, human-gate.md
    all.add(
        endpoint("GET /labs/{labId}/submissions/{submissionId}/source", null)
            .at("labId", ENDED)
            .at("submissionId", IN_ENDED)
            .allows(TA, 200, role, "TA")
            .refuses("TA of another class", OTHER_TA, "lab-not-found")
            .hides("labId", "lab-not-found", OTHER_LAB)
            .hides("submissionId", "submission-not-found", IN_OTHER_LAB));
    for (String name :
        List.of(
            "GET /labs/{labId}/review-queue",
            "GET /labs/{labId}/model-usage",
            "POST /labs/{labId}/review-sample")) {
      all.add(
          endpoint(name, null)
              .at("labId", ENDED)
              .allows(TA, 200, role, "TA")
              .refuses("TA of another class", OTHER_TA, "lab-not-found")
              .hides("labId", "lab-not-found", OTHER_LAB));
    }
    all.add(
        endpoint("PUT /labs/{labId}/findings/{submissionId}/{constraintCode}/review", REVIEW_BODY)
            .at("labId", ENDED)
            .at("submissionId", IN_ENDED)
            .at("constraintCode", "C1")
            .allows(TA, 200, role, "TA")
            .refuses("TA of another class", OTHER_TA, "lab-not-found")
            .hides("labId", "lab-not-found", OTHER_LAB)
            .hides("submissionId", "finding-not-found", IN_OTHER_LAB)
            .hides("constraintCode", "finding-not-found", null));
    // Publishing twice is a success, so the lab that is already published shows the owner's case.
    all.add(
        endpoint("POST /labs/{labId}/publish", null)
            .at("labId", PUBLISHED)
            .allows(TA, 200, role, "TA")
            .refuses("TA of another class", OTHER_TA, "lab-not-found")
            .hides("labId", "lab-not-found", OTHER_LAB));

    // appeals.md, grade-adjustments.md
    String appeals = "/labs/{labId}/submissions/{submissionId}/appeals";
    all.add(
        endpoint("GET " + appeals, null)
            .at("labId", PUBLISHED)
            .at("submissionId", IN_PUBLISHED)
            .allows(STUDENT, 200, role, "STUDENT")
            .refuses("another student of the class", CLASSMATE, "submission-not-found")
            .refuses("student of another class", OUTSIDER, "lab-not-found")
            .hides("labId", "lab-not-found", OTHER_LAB)
            .hides("submissionId", "submission-not-found", IN_OTHER_LAB));
    all.add(
        endpoint("POST " + appeals + "/{constraintCode}", "{\"reason\":\"Disagree\"}")
            .at("labId", PUBLISHED)
            .at("submissionId", IN_PUBLISHED)
            .at("constraintCode", "C2")
            .allows(STUDENT, 201, role, "STUDENT")
            .refuses("another student of the class", CLASSMATE, "submission-not-found")
            .refuses("student of another class", OUTSIDER, "lab-not-found")
            .hides("labId", "lab-not-found", OTHER_LAB)
            .hides("submissionId", "submission-not-found", IN_OTHER_LAB)
            .hides("constraintCode", "finding-not-found", null));
    all.add(
        endpoint("GET /labs/{labId}/appeals", null)
            .at("labId", PUBLISHED)
            .allows(TA, 200, role, "TA")
            .refuses("TA of another class", OTHER_TA, "lab-not-found")
            .hides("labId", "lab-not-found", OTHER_LAB));
    all.add(
        endpoint(
                "POST /labs/{labId}/appeals/{appealId}/resolution",
                "{\"decision\":\"accept\",\"reason\":\"Allowed\"}")
            .at("labId", PUBLISHED)
            .at("appealId", APPEAL)
            .allows(TA, 200, role, "TA")
            .refuses("TA of another class", OTHER_TA, "lab-not-found")
            .hides("labId", "lab-not-found", OTHER_LAB)
            .hides("appealId", "appeal-not-found", OTHER_APPEAL));
    all.add(
        endpoint("GET /labs/{labId}/grades", null)
            .at("labId", PUBLISHED)
            .allows(TA, 200, role, "TA")
            .refuses("TA of another class", OTHER_TA, "lab-not-found")
            .hides("labId", "lab-not-found", OTHER_LAB));
    all.add(
        endpoint(
                "POST /labs/{labId}/submissions/{submissionId}/grade-adjustments",
                "{\"score\":8,\"reason\":\"Checked\"}")
            .at("labId", PUBLISHED)
            .at("submissionId", IN_PUBLISHED)
            .allows(TA, 200, role, "TA")
            .refuses("TA of another class", OTHER_TA, "lab-not-found")
            .hides("labId", "lab-not-found", OTHER_LAB)
            .hides("submissionId", "submission-not-found", IN_OTHER_LAB));
    return all;
  }

  private static Stream<Case> refusals() {
    return endpoints().stream().flatMap(e -> e.cases.stream());
  }

  @BeforeEach
  void seed() {
    jdbc.sql("truncate submissions, labs, class_members, class_tas, classes, users cascade")
        .update();
    ROLES.forEach((user, role) ->
        jdbc.sql("insert into users (id, role) values (?, ?)").params(user, role).update());
    jdbc.sql("insert into classes (id, name, invite_code) values (?, 'Home', ?), (?, 'Other', ?)")
        .params(CLASS, "a".repeat(32), OTHER_CLASS, "b".repeat(32))
        .update();
    jdbc.sql("insert into class_tas values (?, ?), (?, ?)")
        .params(CLASS, TA, OTHER_CLASS, OTHER_TA)
        .update();
    jdbc.sql("insert into class_members values (?, ?), (?, ?), (?, ?)")
        .params(CLASS, STUDENT, CLASS, CLASSMATE, OTHER_CLASS, OUTSIDER)
        .update();
    lab(OPEN, CLASS, "1 day", null);
    lab(ENDED, CLASS, "-1 hour", null);
    lab(PUBLISHED, CLASS, "-1 hour", TA);
    lab(OTHER_LAB, OTHER_CLASS, "-1 hour", OTHER_TA);
    lab(UPCOMING, CLASS, "2 days", null);
    jdbc.sql("update labs set opens_at = now() + interval '1 day' where id = ?")
        .param(UPCOMING)
        .update();
    submission(IN_ENDED, ENDED, STUDENT);
    submission(IN_PUBLISHED, PUBLISHED, STUDENT);
    submission(IN_OTHER_LAB, OTHER_LAB, OUTSIDER);
    appeal(APPEAL, PUBLISHED, IN_PUBLISHED, STUDENT);
    appeal(OTHER_APPEAL, OTHER_LAB, IN_OTHER_LAB, OUTSIDER);
  }

  @ParameterizedTest
  @MethodSource("refusals")
  void refusesAndChangesNothing(Case refused) throws Exception {
    Map<String, String> before = contents();
    call(refused.endpoint(), refused.caller(), refused.ids())
        .andExpect(status().is(refused.status()))
        .andExpect(jsonPath("$.type").value("urn:leetkob:problem:" + refused.type()));
    assertEquals(before, contents());
  }

  /** Without this, a refusal could come from a wrong body instead of the access check. */
  @ParameterizedTest
  @MethodSource("endpoints")
  void theOwnerSucceedsWithTheSameRequest(Endpoint endpoint) throws Exception {
    call(endpoint, endpoint.owner, Map.of()).andExpect(status().is(endpoint.success));
  }

  @Test
  void everyEndpointHasItsRow() {
    Set<String> mapped = new TreeSet<>();
    mappings
        .getHandlerMethods()
        .forEach((info, handler) -> {
          if (handler.getBeanType().getName().startsWith("com.leetkob.")) {
            info.getMethodsCondition()
                .getMethods()
                .forEach(method ->
                    info.getPatternValues().forEach(path -> mapped.add(method + " " + path)));
          }
        });
    mapped.removeAll(PUBLIC);
    assertEquals(
        mapped,
        endpoints().stream().map(e -> e.name).collect(Collectors.toCollection(TreeSet::new)));
  }

  @Test
  void everyIdIsTriedUnknownAndMalformed() {
    // Removing somebody who is not in the class is a success (classes.md 1.3.0), so an unknown
    // userId is no refusal.
    for (Endpoint endpoint : endpoints()) {
      for (String variable : endpoint.ids.keySet()) {
        Set<String> tried = endpoint.cases.stream().map(Case::who).collect(Collectors.toSet());
        if (!variable.equals("userId")) {
          assertEquals(true, tried.contains("unknown " + variable), endpoint + " " + variable);
        }
        if (endpoint.ids.get(variable) instanceof UUID) {
          assertEquals(true, tried.contains("malformed " + variable), endpoint + " " + variable);
        }
      }
    }
  }

  private ResultActions call(Endpoint endpoint, UUID caller, Map<String, ?> changed)
      throws Exception {
    String[] parts = endpoint.name.split(" ");
    Map<String, Object> ids = new LinkedHashMap<>(endpoint.ids);
    ids.putAll(changed);
    MockHttpServletRequestBuilder request =
        request(HttpMethod.valueOf(parts[0]), parts[1], ids.values().toArray());
    if (endpoint.body != null) {
      request.contentType(MediaType.APPLICATION_JSON).content(endpoint.body);
      request.header("Idempotency-Key", UNKNOWN.toString());
    }
    if (caller != null) {
      // Real tokens always expire; the event stream closes at that time.
      request.with(
          jwt()
              .jwt(t ->
                  t.subject(caller.toString())
                      .claim("role", ROLES.get(caller))
                      .expiresAt(Instant.now().plusSeconds(600))));
    }
    return mvc.perform(request);
  }

  /** A digest of the rows of every table. */
  private Map<String, String> contents() {
    return jdbc
        .sql("select tablename from pg_tables where schemaname = 'public' order by tablename")
        .query(String.class)
        .list()
        .stream()
        .collect(
            Collectors.toMap(
                table -> table,
                table ->
                    jdbc.sql(
                            "select coalesce(md5(string_agg(t::text, '|' order by t::text)), '')"
                                + " from \""
                                + table
                                + "\" t")
                        .query(String.class)
                        .single()));
  }

  private static Endpoint endpoint(String name, String body) {
    return new Endpoint(name, body);
  }

  private static UUID id(long number) {
    return new UUID(0x1324_0000_4000L, 0x8000_0000_0000_0000L + number);
  }

  private void lab(UUID lab, UUID classId, String due, UUID publishedBy) {
    jdbc.sql(
            """
            insert into labs (id, class_id, title, opens_at, due_at, published_at, published_by)
            values (?, ?, 'Lab', now() - interval '2 days', now() + cast(? as interval),
                    case when cast(? as uuid) is null then null else now() end, ?)
            """)
        .params(lab, classId, due, publishedBy, publishedBy)
        .update();
    jdbc.sql("insert into lab_constraints values (?, 'C1', 1, 'No sort', 3), (?, 'C2', 2, 'x', 2)")
        .params(lab, lab)
        .update();
  }

  private void submission(UUID submission, UUID lab, UUID student) {
    jdbc.sql(
            """
            insert into submissions
              (id, lab_id, student_id, idempotency_key, code, size_bytes, submitted_at)
            values (?, ?, ?, ?, 'sort(a);', 8, now() - interval '3 hours')
            """)
        .params(submission, lab, student, submission.toString())
        .update();
    jdbc.sql(
            """
            insert into judge_jobs (submission_id, enqueued_at, finished_at, result)
            values (?, now(), now(), '{"verdict":"AC","tests":[{"number":1,"verdict":"AC"}]}')
            """)
        .param(submission)
        .update();
    jdbc.sql(
            """
            insert into findings (submission_id, constraint_code, verdict, source, evidence)
            values (?, 'C1', 'violation', 'hard_rule', '[{"line":1,"text":"sort(a);"}]'),
                   (?, 'C2', 'violation', 'hard_rule', '[{"line":1,"text":"sort(a);"}]')
            """)
        .params(submission, submission)
        .update();
  }

  private void appeal(UUID appeal, UUID lab, UUID submission, UUID student) {
    jdbc.sql(
            """
            insert into deduction_appeals
              (id, submission_id, constraint_code, student_id, reason)
            values (?, ?, 'C1', ?, 'Disagree')
            """)
        .params(appeal, submission, student)
        .update();
  }
}
