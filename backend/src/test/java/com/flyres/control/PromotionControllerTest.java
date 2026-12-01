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
import com.flyres.control.strategy.RandomPromotionSelector;
import com.flyres.domain.promotion.Promotion;
import com.flyres.domain.promotion.PromotionOverview;
import com.flyres.domain.promotion.PromotionRequest;
import com.flyres.domain.promotion.PromotionStatus;
import com.flyres.domain.user.User;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Clock;
import java.time.LocalDateTime;
import java.time.ZoneId;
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
    private User agent;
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
        agent = users.findById(2).orElseThrow();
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

    @Test
    void getPromotionsForLogin_firstAndSecondLogin_recordsThreeOnlyOnce() {
        List<Promotion> first = controller.getPromotionsForLogin(customer);
        List<Promotion> second = controller.getPromotionsForLogin(customer);

        assertEquals(3, first.size());
        assertEquals(3, first.stream().map(Promotion::getId).distinct().count());
        assertTrue(first.stream().allMatch(promotion -> promotion.getTargetMonth().equals(current)));
        assertTrue(second.isEmpty());
        assertEquals(3, controller.listMyPromotions(customer).size());
        assertTrue(first.stream().allMatch(promotion -> repository.countDeliveries(promotion.getId()) == 1));
    }

    @Test
    void getPromotionsForLogin_anotherCustomerGetsOwnDeliverySet() throws SQLException {
        User omar = new SqliteUserRepository(database).findById(4).orElseThrow();

        assertEquals(3, controller.getPromotionsForLogin(customer).size());
        assertEquals(3, controller.getPromotionsForLogin(omar).size());
        assertEquals(3, deliveryCountForCustomer(customer.getId(), current));
        assertEquals(3, deliveryCountForCustomer(omar.getId(), current));
    }

    @Test
    void getPromotionsForLogin_newMonth_returnsNewSetAndFewerThanThreeReturnsAll() {
        List<Promotion> firstMonth = controller.getPromotionsForLogin(customer);
        YearMonth nextMonth = current.plusMonths(1);
        PromotionController nextMonthController = controllerAt(nextMonth, 11);

        List<Promotion> secondMonth = nextMonthController.getPromotionsForLogin(customer);

        assertEquals(3, firstMonth.size());
        assertEquals(2, secondMonth.size());
        assertEquals(2, nextMonthController.listMyPromotions(customer).size());
        assertTrue(secondMonth.stream().allMatch(promotion -> promotion.getTargetMonth().equals(nextMonth)));
    }

    @Test
    void getPromotionsForLogin_emptyMonth_recordsNothingAndCanDeliverAfterAddition() throws SQLException {
        YearMonth emptyMonth = current.plusMonths(2);
        PromotionController emptyMonthController = controllerAt(emptyMonth, 15);

        assertTrue(emptyMonthController.getPromotionsForLogin(customer).isEmpty());
        assertEquals(0, deliveryCountForCustomer(customer.getId(), emptyMonth));

        controller.createPromotion(admin, new PromotionRequest("Late offer", "Added later", emptyMonth));
        assertEquals(1, emptyMonthController.getPromotionsForLogin(customer).size());
        assertEquals(1, deliveryCountForCustomer(customer.getId(), emptyMonth));
    }

    @Test
    void getPromotionsForLogin_noScheduledPromotions_recordsNothing() throws SQLException {
        for (long id = 1; id <= 4; id++) controller.archivePromotion(admin, id);

        assertTrue(controller.getPromotionsForLogin(customer).isEmpty());
        assertEquals(0, deliveryCountForCustomer(customer.getId(), current));
    }

    @Test
    void getPromotionsForLogin_asAgent_isDeniedAndDoesNotDeliver() throws SQLException {
        assertThrows(AccessDeniedException.class, () -> controller.getPromotionsForLogin(agent));
        assertThrows(AccessDeniedException.class, () -> controller.getPromotionsForLogin(admin));
        assertEquals(0, deliveryCountForCustomer(agent.getId(), current));
    }

    @Test
    void listMyPromotions_hidesArchivedDeliveries() {
        List<Promotion> delivered = controller.getPromotionsForLogin(customer);
        long archivedId = delivered.get(0).getId();

        controller.archivePromotion(admin, archivedId);

        assertEquals(2, controller.listMyPromotions(customer).size());
        assertEquals(1, repository.countDeliveries(archivedId));
    }

    @Test
    void getPromotionsForLogin_usesClockMonthAcrossDecemberToJanuary() {
        YearMonth december = YearMonth.of(2030, 12);
        YearMonth january = YearMonth.of(2031, 1);
        PromotionController decemberController = controllerAt(december, 23);
        PromotionController januaryController = controllerAt(january, 23);
        controller.createPromotion(admin, new PromotionRequest("December", "End of year", december));
        controller.createPromotion(admin, new PromotionRequest("January", "New year", january));

        assertEquals("December", decemberController.getPromotionsForLogin(customer).get(0).getTitle());
        assertEquals("January", januaryController.getPromotionsForLogin(customer).get(0).getTitle());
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

    private PromotionController controllerAt(YearMonth month, long seed) {
        ZoneId zone = clock.getZone();
        LocalDateTime start = month.atDay(1).atStartOfDay();
        Clock fixed = Clock.fixed(start.atZone(zone).toInstant(), zone);
        return new PromotionController(repository, new TransactionRunner(database), fixed,
                new RandomPromotionSelector(new Random(seed)));
    }

    private int deliveryCountForCustomer(long customerId, YearMonth month) throws SQLException {
        try (PreparedStatement statement = database.getConnection().prepareStatement(
                "SELECT count(*) FROM promotion_deliveries WHERE customer_id = ? AND delivery_month = ?")) {
            statement.setLong(1, customerId);
            statement.setString(2, month.toString());
            try (ResultSet row = statement.executeQuery()) {
                row.next();
                return row.getInt(1);
            }
        }
    }
}
