package com.flyres.data.sqlite;

import com.flyres.common.exception.DataAccessException;
import com.flyres.data.DatabaseManager;
import com.flyres.domain.promotion.Promotion;
import com.flyres.domain.promotion.PromotionDelivery;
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
    private static final String COLUMNS = "id, title, description, target_month, status, created_at, "
            + "discount_percent, origin_code, destination_code";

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
    public List<Promotion> findScheduledForMonth(YearMonth month) {
        String sql = "SELECT " + COLUMNS + " FROM promotions WHERE target_month = ? AND status = 'SCHEDULED' "
                + "ORDER BY id";
        try (PreparedStatement statement = database.getConnection().prepareStatement(sql)) {
            statement.setString(1, MONTH.format(month));
            try (ResultSet rows = statement.executeQuery()) {
                List<Promotion> found = new ArrayList<>();
                while (rows.next()) found.add(toPromotion(rows));
                return found;
            }
        } catch (SQLException e) {
            throw new DataAccessException("Could not load scheduled promotions for " + month, e);
        }
    }

    @Override
    public Promotion insert(Promotion promotion) {
        String sql = "INSERT INTO promotions (title, description, target_month, status, created_at, discount_percent, "
                + "origin_code, destination_code) VALUES (?, ?, ?, 'SCHEDULED', ?, ?, ?, ?) RETURNING id";
        try (PreparedStatement statement = database.getConnection().prepareStatement(sql)) {
            statement.setString(1, promotion.getTitle());
            statement.setString(2, promotion.getDescription());
            statement.setString(3, MONTH.format(promotion.getTargetMonth()));
            statement.setString(4, TIMESTAMP.format(promotion.getCreatedAt()));
            statement.setInt(5, promotion.getDiscountPercent());
            statement.setString(6, promotion.getOriginCode());
            statement.setString(7, promotion.getDestinationCode());
            try (ResultSet row = statement.executeQuery()) {
                row.next();
                return new Promotion(row.getLong(1), promotion.getTitle(), promotion.getDescription(),
                        promotion.getTargetMonth(), PromotionStatus.SCHEDULED, promotion.getCreatedAt(),
                        promotion.getDiscountPercent(), promotion.getOriginCode(), promotion.getDestinationCode());
            }
        } catch (SQLException e) {
            throw new DataAccessException("Could not insert promotion", e);
        }
    }

    @Override
    public void update(long id, PromotionRequest request) {
        String sql = "UPDATE promotions SET title = ?, description = ?, target_month = ?, discount_percent = ?, "
                + "origin_code = ?, destination_code = ? "
                + "WHERE id = ? AND status = 'SCHEDULED'";
        try (PreparedStatement statement = database.getConnection().prepareStatement(sql)) {
            statement.setString(1, request.title());
            statement.setString(2, request.description());
            statement.setString(3, MONTH.format(request.targetMonth()));
            statement.setInt(4, request.discountPercent());
            statement.setString(5, request.originCode());
            statement.setString(6, request.destinationCode());
            statement.setLong(7, id);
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

    @Override
    public boolean existsForCustomerAndMonth(long customerId, YearMonth month) {
        String sql = "SELECT 1 FROM promotion_deliveries WHERE customer_id = ? AND delivery_month = ? LIMIT 1";
        try (PreparedStatement statement = database.getConnection().prepareStatement(sql)) {
            statement.setLong(1, customerId);
            statement.setString(2, MONTH.format(month));
            try (ResultSet row = statement.executeQuery()) {
                return row.next();
            }
        } catch (SQLException e) {
            throw new DataAccessException("Could not check promotion deliveries for customer " + customerId, e);
        }
    }

    @Override
    public PromotionDelivery insert(PromotionDelivery delivery) {
        String sql = "INSERT INTO promotion_deliveries (promotion_id, customer_id, delivery_month, delivered_at) "
                + "VALUES (?, ?, ?, ?) RETURNING id";
        try (PreparedStatement statement = database.getConnection().prepareStatement(sql)) {
            statement.setLong(1, delivery.promotionId());
            statement.setLong(2, delivery.customerId());
            statement.setString(3, MONTH.format(delivery.deliveryMonth()));
            statement.setString(4, TIMESTAMP.format(delivery.deliveredAt()));
            try (ResultSet row = statement.executeQuery()) {
                row.next();
                return new PromotionDelivery(row.getLong(1), delivery.promotionId(), delivery.customerId(),
                        delivery.deliveryMonth(), delivery.deliveredAt());
            }
        } catch (SQLException e) {
            throw new DataAccessException("Could not record promotion delivery", e);
        }
    }

    @Override
    public List<Promotion> findDeliveredPromotions(long customerId, YearMonth month) {
        String sql = "SELECT p." + COLUMNS.replace(", ", ", p.") + " FROM promotion_deliveries d "
                + "JOIN promotions p ON p.id = d.promotion_id "
                + "WHERE d.customer_id = ? AND d.delivery_month = ? AND p.status = 'SCHEDULED' "
                + "ORDER BY d.delivered_at, d.id";
        try (PreparedStatement statement = database.getConnection().prepareStatement(sql)) {
            statement.setLong(1, customerId);
            statement.setString(2, MONTH.format(month));
            try (ResultSet rows = statement.executeQuery()) {
                List<Promotion> found = new ArrayList<>();
                while (rows.next()) found.add(toPromotion(rows));
                return found;
            }
        } catch (SQLException e) {
            throw new DataAccessException("Could not load delivered promotions for customer " + customerId, e);
        }
    }

    private static Promotion toPromotion(ResultSet row) throws SQLException {
        return new Promotion(row.getLong("id"), row.getString("title"), row.getString("description"),
                YearMonth.parse(row.getString("target_month"), MONTH),
                PromotionStatus.valueOf(row.getString("status")),
                LocalDateTime.parse(row.getString("created_at"), TIMESTAMP),
                row.getInt("discount_percent"), row.getString("origin_code"), row.getString("destination_code"));
    }
}
