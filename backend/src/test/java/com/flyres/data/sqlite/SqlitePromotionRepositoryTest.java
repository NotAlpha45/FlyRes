package com.flyres.data.sqlite;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.flyres.data.DatabaseManager;
import com.flyres.domain.promotion.Promotion;
import com.flyres.domain.promotion.PromotionRequest;
import com.flyres.domain.promotion.PromotionStatus;
import java.time.LocalDateTime;
import java.time.YearMonth;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class SqlitePromotionRepositoryTest {
    private DatabaseManager database;
    private SqlitePromotionRepository repository;

    @BeforeEach
    void setUp() {
        database = DatabaseManager.forTestingWithSeedData();
        repository = new SqlitePromotionRepository(database);
    }

    @AfterEach
    void tearDown() {
        database.close();
    }

    @Test
    void findAll_seededAndMonthFilter_returnsExpectedPromotions() {
        List<Promotion> all = repository.findAll(null);
        YearMonth current = YearMonth.now();

        assertEquals(7, all.size());
        assertEquals(5, repository.findAll(current).size());
        assertTrue(repository.findAll(current.plusMonths(1)).stream()
                .allMatch(promotion -> promotion.getTargetMonth().equals(current.plusMonths(1))));
        assertTrue(repository.findAll(current).stream().anyMatch(promotion -> promotion.getStatus() == PromotionStatus.ARCHIVED));
    }

    @Test
    void insert_update_archive_preservesHistoryAndReadsYearMonth() {
        YearMonth target = YearMonth.of(2031, 1);
        LocalDateTime created = LocalDateTime.of(2030, 12, 3, 9, 15, 0);
        Promotion inserted = repository.insert(Promotion.scheduled("New year", "Details", target, created));

        assertTrue(inserted.getId() > 0);
        assertEquals(target, repository.findById(inserted.getId()).orElseThrow().getTargetMonth());
        assertEquals(created, repository.findById(inserted.getId()).orElseThrow().getCreatedAt());

        repository.update(inserted.getId(), new PromotionRequest("Edited", "Updated", target.plusMonths(1)));
        assertEquals("Edited", repository.findById(inserted.getId()).orElseThrow().getTitle());
        assertEquals(target.plusMonths(1), repository.findById(inserted.getId()).orElseThrow().getTargetMonth());

        repository.markArchived(inserted.getId());
        assertEquals(PromotionStatus.ARCHIVED, repository.findById(inserted.getId()).orElseThrow().getStatus());
        assertEquals(0, repository.countDeliveries(inserted.getId()));
        assertFalse(repository.findById(999).isPresent());
    }
}
