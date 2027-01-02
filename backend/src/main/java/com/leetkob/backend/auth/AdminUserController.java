package com.leetkob.backend.auth;

import com.leetkob.backend.auth.AdminUserService.CreatedAccount;
import com.leetkob.backend.auth.AdminUserService.NewAccount;
import com.leetkob.backend.problem.ApiException;
import com.leetkob.backend.problem.ApiException.FieldError;
import com.leetkob.backend.problem.ProblemType;
import jakarta.servlet.http.HttpServletRequest;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.InvalidMediaTypeException;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RestController;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** Accounts created and reset by an administrator, as specified in docs/contract/admin-users.md. */
@RestController
class AdminUserController {

  static final int MAX_BODY_BYTES = 4096;
  static final int MAX_DISPLAY_NAME_CHARS = 100;
  private static final Set<String> FIELDS = Set.of("email", "displayName", "role");
  private static final Set<String> ROLES = Set.of("TA", "STUDENT");

  /** A lower-case ASCII address: a dot-atom, then a domain of at least two labels. */
  private static final Pattern EMAIL =
      Pattern.compile(
          "[a-z0-9!#$%&'*+/=?^_`{|}~-]++(?:\\.[a-z0-9!#$%&'*+/=?^_`{|}~-]++)*+"
              + "@[a-z0-9](?:[a-z0-9-]{0,61}[a-z0-9])?"
              + "(?:\\.[a-z0-9](?:[a-z0-9-]{0,61}[a-z0-9])?)+");

  private final AdminUserService service;
  private final JsonMapper json;

  AdminUserController(AdminUserService service, JsonMapper json) {
    this.service = service;
    this.json = json;
  }

  @PostMapping("/admin/users")
  ResponseEntity<CreatedAccount> create(
      @AuthenticationPrincipal Jwt jwt, HttpServletRequest request) throws IOException {
    service.requireAdmin(jwt); // before the body, so nobody else learns its rules
    checkContentType(request);
    CreatedAccount created = service.create(account(request));
    return ResponseEntity.status(HttpStatus.CREATED)
        .cacheControl(CacheControl.noStore())
        .body(created);
  }

  @PostMapping("/admin/users/{userId}/password-reset")
  ResponseEntity<CreatedAccount> resetPassword(
      @AuthenticationPrincipal Jwt jwt, @PathVariable String userId) {
    service.requireAdmin(jwt);
    UUID user;
    try {
      user = UUID.fromString(userId);
    } catch (IllegalArgumentException e) {
      throw invalid("userId", "Must be a UUID.");
    }
    return ResponseEntity.ok()
        .cacheControl(CacheControl.noStore())
        .body(service.resetPassword(user));
  }

  private static void checkContentType(HttpServletRequest request) {
    String header = request.getContentType();
    boolean ok = false;
    if (header != null) {
      try {
        MediaType type = MediaType.parseMediaType(header);
        ok =
            MediaType.APPLICATION_JSON.equalsTypeAndSubtype(type)
                && (type.getCharset() == null || StandardCharsets.UTF_8.equals(type.getCharset()));
      } catch (InvalidMediaTypeException e) {
        ok = false;
      }
    }
    if (!ok) {
      throw new ApiException(
          ProblemType.UNSUPPORTED_MEDIA_TYPE, "Content-Type must be application/json (UTF-8).");
    }
  }

  private NewAccount account(HttpServletRequest request) throws IOException {
    JsonNode root = readObject(request);
    for (String name : root.propertyNames()) {
      if (!FIELDS.contains(name)) {
        throw invalid("body", "Only email, displayName and role are accepted.");
      }
    }
    String email = checkEmail(text(root, "email"));
    String displayName = checkDisplayName(text(root, "displayName"));
    String role = text(root, "role");
    if (!ROLES.contains(role)) {
      throw invalid("role", "Must be TA or STUDENT.");
    }
    return new NewAccount(email, displayName, role);
  }

  /** The trimmed, lower-case address, or a 400 that names {@code email}. */
  static String checkEmail(String value) {
    String email = value.strip().toLowerCase(Locale.ROOT);
    if (email.length() > AuthController.MAX_EMAIL_CHARS) {
      throw invalid("email", "Must be at most " + AuthController.MAX_EMAIL_CHARS + " characters.");
    }
    if (!EMAIL.matcher(email).matches()) {
      throw invalid("email", "Must be an email address.");
    }
    return email;
  }

  /** The trimmed name, or a 400 that names {@code displayName}. */
  static String checkDisplayName(String value) {
    if (value.codePoints().anyMatch(AdminUserController::notText)) {
      throw invalid("displayName", "Must not contain control characters.");
    }
    String displayName = value.strip();
    if (displayName.isEmpty() || displayName.length() > MAX_DISPLAY_NAME_CHARS) {
      throw invalid("displayName", "Must contain 1 to " + MAX_DISPLAY_NAME_CHARS + " characters.");
    }
    return displayName;
  }

  private JsonNode readObject(HttpServletRequest request) throws IOException {
    byte[] bytes = request.getInputStream().readNBytes(MAX_BODY_BYTES + 1);
    if (bytes.length > MAX_BODY_BYTES) {
      throw invalid("body", "Body must be at most " + MAX_BODY_BYTES + " bytes.");
    }
    JsonNode root;
    try {
      String text =
          StandardCharsets.UTF_8
              .newDecoder()
              .onMalformedInput(CodingErrorAction.REPORT)
              .onUnmappableCharacter(CodingErrorAction.REPORT)
              .decode(ByteBuffer.wrap(bytes))
              .toString();
      root = json.readTree(text);
    } catch (CharacterCodingException | JacksonException e) {
      throw invalid("body", "Body is not valid UTF-8 JSON.");
    }
    if (root == null || !root.isObject()) {
      throw invalid("body", "Body must be a single JSON object.");
    }
    return root;
  }

  private static String text(JsonNode root, String field) {
    JsonNode value = root.get(field);
    if (value == null || !value.isString()) {
      throw invalid(field, "Required, must be a string.");
    }
    return value.stringValue();
  }

  /** A control character, or half of a surrogate pair, which PostgreSQL cannot store. */
  private static boolean notText(int codePoint) {
    return Character.isISOControl(codePoint) || Character.getType(codePoint) == Character.SURROGATE;
  }

  private static ApiException invalid(String field, String detail) {
    return new ApiException(
        ProblemType.INVALID_REQUEST,
        "The request is invalid.",
        List.of(new FieldError(field, detail)));
  }
}
