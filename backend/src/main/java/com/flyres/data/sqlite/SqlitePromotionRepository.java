package com.flyres.data.sqlite;

import com.flyres.common.exception.DataAccessException;
import com.flyres.data.DatabaseManager;
import com.flyres.domain.promotion.Promotion;
import com.flyres.domain.promotion.PromotionRequest;
import com.flyres.domain.promotion.PromotionStatus;
import com.flyres.repository.PromotionRepository;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDateTime;
import java.time.YearMonth;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/** SQLite persistence for scheduled and archived promotions. */
public final class SqlitePromotionRepository implements PromotionRepository {
    private static final DateTimeFormatter MONTH = DateTimeFormatter.ofPattern("uuuu-MM");
    private static final DateTimeFormatter TIMESTAMP = DateTimeFormatter.ofPattern("uuuu-MM-dd'T'HH:mm:ss");
    private static final String COLUMNS = "id, title, description, target_month, status, created_at";

    private final DatabaseManager database;

    public SqlitePromotionRepository(DatabaseManager database) {
        this.database = database;
    }

    @Override
    public List<Promotion> findAll(YearMonth month) {
        String sql = "SELECT " + COLUMNS + " FROM promotions"
                + (month == null ? "" : " WHERE target_month = ?")
                + " ORDER BY target_month, id";
        try (PreparedStatement statement = database.getConnection().prepareStatement(sql)) {
            if (month != null) {
                statement.setString(1, MONTH.format(month));
            }
            try (ResultSet rows = statement.executeQuery()) {
                List<Promotion> found = new ArrayList<>();
                while (rows.next()) {
                    found.add(toPromotion(rows));
                }
                return found;
            }
        } catch (SQLException e) {
            throw new DataAccessException("Could not load promotions", e);
        }
    }

    @Override
    public Optional<Promotion> findById(long id) {
        String sql = "SELECT " + COLUMNS + " FROM promotions WHERE id = ?";
        try (PreparedStatement statement = database.getConnection().prepareStatement(sql)) {
            statement.setLong(1, id);
            try (ResultSet row = statement.executeQuery()) {
                return row.next() ? Optional.of(toPromotion(row)) : Optional.empty();
            }
        } catch (SQLException e) {
            throw new DataAccessException("Could not load promotion " + id, e);
        }
    }

    @Override
    public Promotion insert(Promotion promotion) {
        String sql = "INSERT INTO promotions (title, description, target_month, status, created_at) "
                + "VALUES (?, ?, ?, 'SCHEDULED', ?) RETURNING id";
        try (PreparedStatement statement = database.getConnection().prepareStatement(sql)) {
            statement.setString(1, promotion.getTitle());
            statement.setString(2, promotion.getDescription());
            statement.setString(3, MONTH.format(promotion.getTargetMonth()));
            statement.setString(4, TIMESTAMP.format(promotion.getCreatedAt()));
            try (ResultSet row = statement.executeQuery()) {
                row.next();
                return new Promotion(row.getLong(1), promotion.getTitle(), promotion.getDescription(),
                        promotion.getTargetMonth(), PromotionStatus.SCHEDULED, promotion.getCreatedAt());
            }
        } catch (SQLException e) {
            throw new DataAccessException("Could not insert promotion", e);
        }
    }

    @Override
    public void update(long id, PromotionRequest request) {
        String sql = "UPDATE promotions SET title = ?, description = ?, target_month = ? "
                + "WHERE id = ? AND status = 'SCHEDULED'";
        try (PreparedStatement statement = database.getConnection().prepareStatement(sql)) {
            statement.setString(1, request.title());
            statement.setString(2, request.description());
            statement.setString(3, MONTH.format(request.targetMonth()));
            statement.setLong(4, id);
            if (statement.executeUpdate() != 1) {
                throw new IllegalStateException("Promotion " + id + " is not scheduled");
            }
        } catch (SQLException e) {
            throw new DataAccessException("Could not update promotion " + id, e);
        }
    }

    @Override
    public void markArchived(long id) {
        try (PreparedStatement statement = database.getConnection().prepareStatement(
                "UPDATE promotions SET status = 'ARCHIVED' WHERE id = ? AND status = 'SCHEDULED'")) {
            statement.setLong(1, id);
            if (statement.executeUpdate() != 1) {
                throw new IllegalStateException("Promotion " + id + " is not scheduled");
            }
        } catch (SQLException e) {
            throw new DataAccessException("Could not archive promotion " + id, e);
        }
    }

    @Override
    public int countDeliveries(long promotionId) {
        try (PreparedStatement statement = database.getConnection().prepareStatement(
                "SELECT count(*) FROM promotion_deliveries WHERE promotion_id = ?")) {
            statement.setLong(1, promotionId);
            try (ResultSet row = statement.executeQuery()) {
                row.next();
                return row.getInt(1);
            }
        } catch (SQLException e) {
            throw new DataAccessException("Could not count deliveries for promotion " + promotionId, e);
        }
    }

    private static Promotion toPromotion(ResultSet row) throws SQLException {
        return new Promotion(row.getLong("id"), row.getString("title"), row.getString("description"),
                YearMonth.parse(row.getString("target_month"), MONTH),
                PromotionStatus.valueOf(row.getString("status")),
                LocalDateTime.parse(row.getString("created_at"), TIMESTAMP));
    }
}
