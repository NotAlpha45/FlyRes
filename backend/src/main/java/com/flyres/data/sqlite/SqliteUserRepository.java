package com.flyres.data.sqlite;

import com.flyres.common.exception.DataAccessException;
import com.flyres.common.security.PasswordHash;
import com.flyres.data.DatabaseManager;
import com.flyres.domain.user.Customer;
import com.flyres.domain.user.Role;
import com.flyres.domain.user.User;
import com.flyres.domain.user.UserFactory;
import com.flyres.repository.NewUser;
import com.flyres.repository.UserCredentials;
import com.flyres.repository.UserRepository;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/** SQLite implementation of {@link UserRepository}. The {@code email} column is {@code COLLATE NOCASE}. */
public final class SqliteUserRepository implements UserRepository {

    /** ISO-8601 to the second, matching the seed data. */
    static final DateTimeFormatter TIMESTAMP = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss");

    private static final String COLUMNS =
            "id, role, email, password_hash, password_salt, first_name, last_name, phone, created_at";

    private final DatabaseManager database;

    public SqliteUserRepository(DatabaseManager database) {
        this.database = database;
    }

    @Override
    public Optional<User> findById(long id) {
        String sql = "SELECT " + COLUMNS + " FROM users WHERE id = ?";
        try (PreparedStatement statement = connection().prepareStatement(sql)) {
            statement.setLong(1, id);
            try (ResultSet row = statement.executeQuery()) {
                return row.next() ? Optional.of(toUser(row)) : Optional.empty();
            }
        } catch (SQLException e) {
            throw new DataAccessException("Could not load user " + id, e);
        }
    }

    @Override
    public Optional<UserCredentials> findCredentialsByEmail(String email) {
        String sql = "SELECT " + COLUMNS + " FROM users WHERE email = ?";
        try (PreparedStatement statement = connection().prepareStatement(sql)) {
            statement.setString(1, email);
            try (ResultSet row = statement.executeQuery()) {
                if (!row.next()) {
                    return Optional.empty();
                }
                PasswordHash password = new PasswordHash(row.getString("password_hash"), row.getString("password_salt"));
                return Optional.of(new UserCredentials(toUser(row), password));
            }
        } catch (SQLException e) {
            throw new DataAccessException("Could not look up user by email", e);
        }
    }

    @Override
    public boolean existsByEmail(String email) {
        String sql = "SELECT 1 FROM users WHERE email = ?";
        try (PreparedStatement statement = connection().prepareStatement(sql)) {
            statement.setString(1, email);
            try (ResultSet row = statement.executeQuery()) {
                return row.next();
            }
        } catch (SQLException e) {
            throw new DataAccessException("Could not check whether an email is registered", e);
        }
    }

    @Override
    public boolean existsByEmailExcluding(String email, long userId) {
        String sql = "SELECT 1 FROM users WHERE email = ? AND id <> ?";
        try (PreparedStatement statement = connection().prepareStatement(sql)) {
            statement.setString(1, email);
            statement.setLong(2, userId);
            try (ResultSet row = statement.executeQuery()) {
                return row.next();
            }
        } catch (SQLException e) {
            throw new DataAccessException("Could not check whether an email is taken", e);
        }
    }

    @Override
    public void updateProfile(long userId, String firstName, String lastName, String email, String phone) {
        String sql = "UPDATE users SET first_name = ?, last_name = ?, email = ?, phone = ? WHERE id = ?";
        try (PreparedStatement statement = connection().prepareStatement(sql)) {
            statement.setString(1, firstName);
            statement.setString(2, lastName);
            statement.setString(3, email);
            statement.setString(4, phone);
            statement.setLong(5, userId);
            statement.executeUpdate();
        } catch (SQLException e) {
            throw new DataAccessException("Could not update user " + userId, e);
        }
    }

    @Override
    public void updatePassword(long userId, PasswordHash password) {
        String sql = "UPDATE users SET password_hash = ?, password_salt = ? WHERE id = ?";
        try (PreparedStatement statement = connection().prepareStatement(sql)) {
            statement.setString(1, password.hash());
            statement.setString(2, password.salt());
            statement.setLong(3, userId);
            statement.executeUpdate();
        } catch (SQLException e) {
            throw new DataAccessException("Could not update the password of user " + userId, e);
        }
    }

    @Override
    public User insert(NewUser user) {
        String sql = """
                INSERT INTO users (role, email, password_hash, password_salt, first_name, last_name, phone, created_at)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?)
                RETURNING id""";
        try (PreparedStatement statement = connection().prepareStatement(sql)) {
            statement.setString(1, user.role().name());
            statement.setString(2, user.email());
            statement.setString(3, user.password().hash());
            statement.setString(4, user.password().salt());
            statement.setString(5, user.firstName());
            statement.setString(6, user.lastName());
            statement.setString(7, user.phone());
            statement.setString(8, TIMESTAMP.format(user.createdAt()));
            try (ResultSet row = statement.executeQuery()) {
                row.next();
                long id = row.getLong(1);
                return UserFactory.create(user.role(), id, user.email(), user.firstName(), user.lastName(),
                        user.phone(), user.createdAt());
            }
        } catch (SQLException e) {
            throw new DataAccessException("Could not insert user", e);
        }
    }

    @Override
    public List<Customer> searchCustomers(String query) {
        // SQLite's LIKE ignores ASCII case. Every pattern is the same "%query%", with % and _ escaped.
        String sql = "SELECT " + COLUMNS + """
                 FROM users
                WHERE role = 'CUSTOMER'
                  AND (first_name LIKE ? ESCAPE '\\'
                       OR last_name LIKE ? ESCAPE '\\'
                       OR first_name || ' ' || last_name LIKE ? ESCAPE '\\'
                       OR email LIKE ? ESCAPE '\\'
                       OR phone LIKE ? ESCAPE '\\')
                ORDER BY last_name COLLATE NOCASE, first_name COLLATE NOCASE, id""";
        String pattern = "%" + escapeLike(query == null ? "" : query.strip()) + "%";
        try (PreparedStatement statement = connection().prepareStatement(sql)) {
            for (int i = 1; i <= 5; i++) {
                statement.setString(i, pattern);
            }
            try (ResultSet rows = statement.executeQuery()) {
                List<Customer> found = new ArrayList<>();
                while (rows.next()) {
                    found.add((Customer) toUser(rows));
                }
                return found;
            }
        } catch (SQLException e) {
            throw new DataAccessException("Could not search customers", e);
        }
    }

    /** Escapes LIKE's wildcards so the user's text is matched literally; {@code \} is the escape character. */
    static String escapeLike(String text) {
        return text.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_");
    }

    private Connection connection() {
        return database.getConnection();
    }

    private static User toUser(ResultSet row) throws SQLException {
        return UserFactory.create(
                Role.valueOf(row.getString("role")),
                row.getLong("id"),
                row.getString("email"),
                row.getString("first_name"),
                row.getString("last_name"),
                row.getString("phone"),
                LocalDateTime.parse(row.getString("created_at")));
    }
}
