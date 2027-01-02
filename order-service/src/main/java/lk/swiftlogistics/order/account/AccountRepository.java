package lk.swiftlogistics.order.account;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
class AccountRepository {

    private final JdbcClient jdbc;

    AccountRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    /** Returns nothing when the email is already used. The database decides, so two requests at once are safe. */
    Optional<Account> insert(String email, String name, String passwordHash, Role role) {
        return jdbc.sql("""
                        INSERT INTO app_user (email, name, password_hash, role)
                        VALUES (:email, :name, :passwordHash, :role)
                        ON CONFLICT (email) DO NOTHING
                        RETURNING id, email, name, role
                        """)
                .param("email", email)
                .param("name", name)
                .param("passwordHash", passwordHash)
                .param("role", role.name())
                .query(Account.class)
                .optional();
    }

    Optional<Account> findById(UUID id) {
        return jdbc.sql("SELECT id, email, name, role FROM app_user WHERE id = :id")
                .param("id", id)
                .query(Account.class)
                .optional();
    }

    Optional<Account> findByEmail(String email) {
        return jdbc.sql("SELECT id, email, name, role FROM app_user WHERE email = :email")
                .param("email", email)
                .query(Account.class)
                .optional();
    }

    Optional<String> findPasswordHash(String email) {
        return jdbc.sql("SELECT password_hash FROM app_user WHERE email = :email")
                .param("email", email)
                .query(String.class)
                .optional();
    }

    /** By name. The id decides when two users have the same name. */
    List<Account> findByRole(Role role) {
        return jdbc.sql("SELECT id, email, name, role FROM app_user WHERE role = :role ORDER BY name, id")
                .param("role", role.name())
                .query(Account.class)
                .list();
    }

    boolean operatorExists() {
        return jdbc.sql("SELECT EXISTS (SELECT 1 FROM app_user WHERE role = 'OPERATOR')")
                .query(Boolean.class)
                .single();
    }
}
