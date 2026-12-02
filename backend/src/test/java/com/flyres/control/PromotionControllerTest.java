package com.flyres.control;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.flyres.common.exception.AccessDeniedException;
import com.flyres.common.exception.BookingException;
import com.flyres.common.exception.NotFoundException;
import com.flyres.common.exception.ValidationException;
import com.flyres.data.DatabaseManager;
import com.flyres.data.TransactionRunner;
import com.flyres.data.sqlite.SqlitePromotionRepository;
import com.flyres.data.sqlite.SqliteUserRepository;
import com.flyres.domain.promotion.Promotion;
import com.flyres.domain.promotion.PromotionOverview;
import com.flyres.domain.promotion.PromotionRequest;
import com.flyres.domain.promotion.PromotionStatus;
import com.flyres.domain.user.User;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Clock;
import java.time.YearMonth;
import java.util.List;
import java.util.Random;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class PromotionControllerTest {
    private DatabaseManager database;
    private SqlitePromotionRepository repository;
    private PromotionController controller;
    private User admin;
    private User customer;
    private Clock clock;
    private YearMonth current;

    @BeforeEach
    void setUp() {
        database = DatabaseManager.forTestingWithSeedData();
        repository = new SqlitePromotionRepository(database);
        clock = Clock.systemDefaultZone();
        current = YearMonth.now(clock);
        controller = new PromotionController(repository, new TransactionRunner(database), clock, new Random(7));
        SqliteUserRepository users = new SqliteUserRepository(database);
        admin = users.findById(1).orElseThrow();
        customer = users.findById(3).orElseThrow();
    }

    @AfterEach
    void tearDown() {
        database.close();
    }

    @Test
    void listPromotions_seeded_returnsSevenAndCurrentMonthHasFourScheduledAndOneArchived() {
        assertEquals(7, controller.listPromotions(admin, null).size());
        List<PromotionOverview> thisMonth = controller.listPromotions(admin, current);
        assertEquals(5, thisMonth.size());
        assertEquals(4, thisMonth.stream().filter(row -> row.promotion().getStatus() == PromotionStatus.SCHEDULED).count());
        assertEquals(1, thisMonth.stream().filter(row -> row.promotion().getStatus() == PromotionStatus.ARCHIVED).count());
    }

    @Test
    void createPromotion_currentMonthAndNextYear_succeeds() {
        Promotion now = controller.createPromotion(admin, new PromotionRequest(" Current ", " News ", current));
        Promotion future = controller.createPromotion(admin,
                new PromotionRequest("Future", "New year", current.plusMonths(2)));

        assertEquals("Current", now.getTitle());
        assertEquals("News", now.getDescription());
        assertEquals(current, now.getTargetMonth());
        assertEquals(current.plusMonths(2), future.getTargetMonth());
        assertEquals(PromotionStatus.SCHEDULED, now.getStatus());
    }

    @Test
    void createPromotion_pastMonthAndBlankOrLongFields_reportsValidationErrors() {
        ValidationException past = assertThrows(ValidationException.class, () -> controller.createPromotion(admin,
                new PromotionRequest("Title", "Description", current.minusMonths(1))));
        assertTrue(past.getFieldErrors().containsKey(PromotionController.TARGET_MONTH));

        ValidationException blank = assertThrows(ValidationException.class, () -> controller.createPromotion(admin,
                new PromotionRequest("  ", "  ", current)));
        assertTrue(blank.getFieldErrors().containsKey(PromotionController.TITLE));
        assertTrue(blank.getFieldErrors().containsKey(PromotionController.DESCRIPTION));

        ValidationException tooLong = assertThrows(ValidationException.class, () -> controller.createPromotion(admin,
                new PromotionRequest("T".repeat(81), "D".repeat(501), current)));
        assertTrue(tooLong.getFieldErrors().containsKey(PromotionController.TITLE));
        assertTrue(tooLong.getFieldErrors().containsKey(PromotionController.DESCRIPTION));
    }

    @Test
    void updatePromotion_withoutDeliveries_updatesDetails() {
        Promotion updated = controller.updatePromotion(admin, 1,
                new PromotionRequest("Updated title", "Updated details", current.plusMonths(1)));

        assertEquals("Updated title", updated.getTitle());
        assertEquals("Updated details", updated.getDescription());
        assertEquals(current.plusMonths(1), updated.getTargetMonth());
        assertEquals("Updated title", repository.findById(1).orElseThrow().getTitle());
    }

    @Test
    void updatePromotion_withDeliveries_isRefused() throws SQLException {
        addDelivery(1);

        BookingException failure = assertThrows(BookingException.class, () -> controller.updatePromotion(admin, 1,
                new PromotionRequest("Changed", "Changed", current)));

        assertEquals(PromotionController.DELIVERED_EDIT_MESSAGE, failure.getMessage());
    }

    @Test
    void updatePromotion_archivedIsRefused() {
        BookingException failure = assertThrows(BookingException.class, () -> controller.updatePromotion(admin, 7,
                new PromotionRequest("Changed", "Changed", current)));
        assertEquals(PromotionController.ARCHIVED_EDIT_MESSAGE, failure.getMessage());
    }

    @Test
    void createPromotion_inDecember_acceptsJanuaryAndRejectsNovember() {
        Clock december = Clock.fixed(java.time.LocalDateTime.of(2030, 12, 31, 23, 0)
                .atZone(java.time.ZoneId.systemDefault()).toInstant(), java.time.ZoneId.systemDefault());
        PromotionController inDecember = new PromotionController(repository, new TransactionRunner(database),
                december, new Random(7));

        Promotion january = inDecember.createPromotion(admin,
                new PromotionRequest("New year", "Fresh fares", YearMonth.of(2031, 1)));
        ValidationException november = assertThrows(ValidationException.class, () -> inDecember.createPromotion(admin,
                new PromotionRequest("Late", "Too late", YearMonth.of(2030, 11))));

        assertEquals(YearMonth.of(2031, 1), january.getTargetMonth());
        assertTrue(november.getFieldErrors().containsKey(PromotionController.TARGET_MONTH));
    }

    @Test
    void archivePromotion_keepsPromotionAndDeliveryHistory() throws SQLException {
        addDelivery(1);

        controller.archivePromotion(admin, 1);

        assertEquals(PromotionStatus.ARCHIVED, repository.findById(1).orElseThrow().getStatus());
        assertEquals(1, repository.countDeliveries(1));
    }

    @Test
    void archivePromotion_alreadyArchivedAndUnknown_haveClearFailures() {
        BookingException archived = assertThrows(BookingException.class, () -> controller.archivePromotion(admin, 7));
        assertEquals("This promotion is already archived.", archived.getMessage());
        assertThrows(NotFoundException.class, () -> controller.archivePromotion(admin, 999));
    }

    @Test
    void promotionOperations_asCustomer_areDenied() {
        assertThrows(AccessDeniedException.class, () -> controller.listPromotions(customer, null));
        assertThrows(AccessDeniedException.class, () -> controller.createPromotion(customer,
                new PromotionRequest("Title", "Description", current)));
        assertThrows(AccessDeniedException.class, () -> controller.updatePromotion(customer, 1,
                new PromotionRequest("Title", "Description", current)));
        assertThrows(AccessDeniedException.class, () -> controller.archivePromotion(customer, 1));
    }

    private void addDelivery(long promotionId) throws SQLException {
        String sql = "INSERT INTO promotion_deliveries (promotion_id, customer_id, delivery_month, delivered_at) "
                + "VALUES (?, ?, ?, '2030-01-01T00:00:00')";
        try (PreparedStatement statement = database.getConnection().prepareStatement(sql)) {
            statement.setLong(1, promotionId);
            statement.setLong(2, customer.getId());
            statement.setString(3, current.toString());
            statement.executeUpdate();
        }
    }
}
