package com.campus.events.auth;

import com.campus.events.contract.*;
import com.campus.events.foundation.*;
import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Service
public class UserService {
    private final AccountRepository accounts;
    private final AccountPort accountPort;
    private final JdbcTemplate jdbc;
    private final PasswordEncoder encoder;
    private final CanonicalJson json;
    public UserService(AccountRepository accounts, AccountPort accountPort, JdbcTemplate jdbc, PasswordEncoder encoder, CanonicalJson json) {
        this.accounts = accounts; this.accountPort = accountPort; this.jdbc = jdbc; this.encoder = encoder; this.json = json;
    }
    public CommandResult list(Actor caller, String purpose) {
        Actor actor = accounts.get(caller.id(), false);
        if (purpose != null && !purpose.equals("staff")) throw ApiException.invalid("purpose仅支持staff");
        if ("staff".equals(purpose)) {
            AuthorizationPolicy.role(actor, Role.APPLICANT);
            var rows = jdbc.query("""
                    SELECT id,display_name,organization_id,enabled FROM app_user
                    WHERE organization_id=? AND enabled AND deleted_at IS NULL ORDER BY created_at DESC,id ASC LIMIT 201
                    """, (rs, i) -> new StaffView(rs.getObject(1, UUID.class), rs.getString(2), rs.getObject(3, UUID.class), rs.getBoolean(4)), actor.organizationId());
            return Responses.list(rows.stream().limit(200).toList(), rows.size() > 200);
        }
        AuthorizationPolicy.permission(actor, Permission.USER_MANAGE);
        var ids = jdbc.query("SELECT id FROM app_user WHERE deleted_at IS NULL ORDER BY created_at DESC,id ASC LIMIT 201", (rs, i) -> rs.getObject(1, UUID.class));
        return Responses.list(ids.stream().limit(200).map(id -> accounts.get(id, false)).toList(), ids.size() > 200);
    }
    public CommandResult organizations(Actor caller) {
        AuthorizationPolicy.permission(accounts.get(caller.id(), false), Permission.USER_MANAGE);
        var rows = jdbc.query("SELECT id,name FROM organization ORDER BY created_at DESC,id ASC LIMIT 201",
                (rs, i) -> new OrganizationView(rs.getObject(1, UUID.class), rs.getString(2)));
        return Responses.list(rows.stream().limit(200).toList(), rows.size() > 200);
    }
    @Transactional(propagation = Propagation.MANDATORY)
    public Actor create(Actor caller, UserCreate input) {
        AuthorizationPolicy.permission(accountPort.lock(caller.id()), Permission.USER_MANAGE);
        var authorization = new AuthorizationInput(input.identity(), input.roles(), input.permissions(), input.approvalScopes(), input.managedResourceIds());
        validateAuthorization(authorization);
        requireOrganization(input.organizationId());
        PasswordPolicy.validateNew(input.password());
        UUID id = UUID.randomUUID();
        // ON CONFLICT避免捕获唯一键异常后继续使用已中止的PostgreSQL事务。
        int inserted = jdbc.update("""
                INSERT INTO app_user(id,organization_id,username,display_name,password_hash,identity)
                VALUES (?,?,?,?,?,?) ON CONFLICT(username) DO NOTHING
                """, id, input.organizationId(), input.username(), input.displayName(), encoder.encode(input.password()), input.identity().name());
        if (inserted == 0) throw new ApiException(409, "INVALID_STATE", "用户名已存在");
        accounts.replace(id, authorization);
        Actor created = accounts.get(id, false);
        history(id, caller.id(), Map.of(), created);
        return created;
    }
    @Transactional(propagation = Propagation.MANDATORY)
    public Actor replace(Actor caller, UUID target, AuthorizationInput input) {
        var locked = lockAccounts(caller.id(), target);
        AuthorizationPolicy.permission(locked.get(caller.id()), Permission.USER_MANAGE);
        validateAuthorization(input);
        Actor before = locked.get(target);
        accounts.replace(target, input);
        Actor after = accounts.get(target, false);
        history(target, caller.id(), before, after);
        return after;
    }
    @Transactional(propagation = Propagation.MANDATORY)
    public void enabled(Actor caller, UUID target, boolean enabled) {
        var locked = lockAccounts(caller.id(), target);
        AuthorizationPolicy.permission(locked.get(caller.id()), Permission.USER_MANAGE);
        Actor before = locked.get(target);
        jdbc.update("UPDATE app_user SET enabled=?,updated_at=now() WHERE id=?", enabled, target);
        if (!enabled) jdbc.update("DELETE FROM auth_session WHERE user_id=?", target);
        history(target, caller.id(), before, accounts.get(target, false));
    }
    /** 本人修改显示名：只改 display_name，写账号变更历史。 */
    @Transactional(propagation = Propagation.MANDATORY)
    public Actor renameSelf(Actor caller, String displayName) {
        Actor before = accounts.get(caller.id(), true);
        AuthorizationPolicy.enabled(before);
        String name = displayName == null ? "" : displayName.trim();
        if (name.isEmpty() || name.codePointCount(0, name.length()) > 50)
            throw ApiException.invalid("显示名需为1-50个字符");
        jdbc.update("UPDATE app_user SET display_name=?, updated_at=now() WHERE id=? AND deleted_at IS NULL", name, before.id());
        Actor after = accounts.get(before.id(), false);
        history(before.id(), before.id(), before, after);
        return after;
    }

    /** 本人修改密码：校验当前密码，更新哈希，并让除当前会话外的其它会话失效。 */
    @Transactional(propagation = Propagation.MANDATORY)
    public void changePassword(Actor caller, String currentPassword, String newPassword, String currentToken) {
        Actor actor = accounts.get(caller.id(), true);
        AuthorizationPolicy.enabled(actor);
        var rows = jdbc.queryForList("SELECT password_hash FROM app_user WHERE id=? AND deleted_at IS NULL", actor.id());
        if (rows.isEmpty()) throw ApiException.notFound();
        String hash = rows.getFirst().get("password_hash").toString();
        boolean currentOk;
        try { currentOk = encoder.matches(currentPassword == null ? "" : currentPassword, hash); }
        catch (IllegalArgumentException ex) { currentOk = false; }
        if (!currentOk) throw ApiException.invalid("当前密码不正确");
        PasswordPolicy.validateNew(newPassword);
        if (encoder.matches(newPassword, hash)) throw ApiException.invalid("新密码不能与当前密码相同");
        jdbc.update("UPDATE app_user SET password_hash=?, updated_at=now() WHERE id=? AND deleted_at IS NULL",
                encoder.encode(newPassword), actor.id());
        // 只保留发起本次修改的会话，其余会话立即失效。
        jdbc.update("DELETE FROM auth_session WHERE user_id=? AND token_hash<>?",
                actor.id(), CanonicalJson.sha256(currentToken));
        history(actor.id(), actor.id(), actor, actor);
    }

    /** 管理员注销账号：逻辑删除，保留历史引用；同时断开全部会话。 */
    @Transactional(propagation = Propagation.MANDATORY)
    public void delete(Actor caller, UUID target) {
        var locked = lockAccounts(caller.id(), target);
        AuthorizationPolicy.permission(locked.get(caller.id()), Permission.USER_MANAGE);
        if (caller.id().equals(target)) throw ApiException.invalid("不能注销当前登录账号");
        Actor victim = locked.get(target);
        if (victim.permissions().contains(Permission.USER_MANAGE)) {
            Integer others = jdbc.queryForObject("""
                    SELECT count(*) FROM app_user u JOIN user_permission p ON p.user_id=u.id
                    WHERE p.permission='USER_MANAGE' AND u.enabled AND u.deleted_at IS NULL AND u.id<>?
                    """, Integer.class, target);
            if (others == null || others == 0)
                throw new ApiException(409, "LAST_ADMIN", "不能注销最后一个拥有账号管理权限的启用账号", Map.of());
        }
        int updated = jdbc.update("UPDATE app_user SET deleted_at=now(), deleted_by=?, enabled=false, updated_at=now() WHERE id=? AND deleted_at IS NULL",
                caller.id(), target);
        if (updated == 0) throw new ApiException(409, "INVALID_STATE", "账号已注销");
        jdbc.update("DELETE FROM auth_session WHERE user_id=?", target);
        history(target, caller.id(), victim, Map.of("deleted", true, "userId", target.toString()));
    }

    private Map<UUID, Actor> lockAccounts(UUID... ids) {
        var result = new HashMap<UUID, Actor>();
        // UUID字符串顺序与PostgreSQL uuid字节顺序一致，避免Java UUID有符号比较差异。
        Arrays.stream(ids).distinct().sorted(Comparator.comparing(UUID::toString)).forEach(id -> result.put(id, accountPort.lock(id)));
        return result;
    }
    private void history(UUID target, UUID actor, Object before, Object after) {
        jdbc.update("INSERT INTO authorization_change(id,user_id,actor_id,before_json,after_json) VALUES (?,?,?,?::jsonb,?::jsonb)",
                UUID.randomUUID(), target, actor, json.write(before), json.write(after));
    }
    private void requireOrganization(UUID id) {
        if (id == null || !Boolean.TRUE.equals(jdbc.queryForObject("SELECT EXISTS(SELECT 1 FROM organization WHERE id=?)", Boolean.class, id))) {
            throw ApiException.invalid("组织不存在");
        }
    }
    private void validateAuthorization(AuthorizationInput input) {
        if (input.identity() == null || input.roles() == null || input.permissions() == null || input.approvalScopes() == null || input.managedResourceIds() == null) {
            throw ApiException.invalid("授权字段必须完整提供");
        }
        unique(input.roles()); unique(input.permissions()); unique(input.managedResourceIds());
        if (!input.roles().contains(Role.ADMIN) && (!input.permissions().isEmpty() || !input.managedResourceIds().isEmpty())) {
            throw ApiException.invalid("移除ADMIN时必须清空管理员权限和资源范围");
        }
        if (!input.roles().contains(Role.APPROVER) && !input.approvalScopes().isEmpty()) {
            throw ApiException.invalid("移除APPROVER时必须清空审批范围");
        }
        var organizations = new HashSet<UUID>();
        for (ApprovalScope scope : input.approvalScopes()) {
            if (scope == null || scope.resourceCategories() == null || !organizations.add(scope.organizationId())) throw ApiException.invalid("审批组织范围重复或缺失");
            requireOrganization(scope.organizationId()); unique(scope.resourceCategories());
            for (String category : scope.resourceCategories()) {
                if (category == null || category.isBlank() || category.equals("*") || !Boolean.TRUE.equals(jdbc.queryForObject(
                        "SELECT EXISTS(SELECT 1 FROM resource WHERE category=?)", Boolean.class, category))) throw ApiException.invalid("资源类别不存在或包含通配符");
            }
        }
        for (UUID resource : input.managedResourceIds()) if (!Boolean.TRUE.equals(jdbc.queryForObject(
                "SELECT EXISTS(SELECT 1 FROM resource WHERE id=?)", Boolean.class, resource))) throw ApiException.invalid("授权资源不存在");
    }
    private static void unique(List<?> values) {
        if (values.stream().anyMatch(Objects::isNull) || values.size() != new HashSet<>(values).size()) throw ApiException.invalid("授权列表不得包含空值或重复值");
    }
}
