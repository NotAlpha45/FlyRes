package com.flyres.data.sqlite;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.flyres.common.exception.DataAccessException;
import com.flyres.common.security.PasswordHash;
import com.flyres.data.DatabaseManager;
import com.flyres.domain.user.Administrator;
import com.flyres.domain.user.Customer;
import com.flyres.domain.user.FlightAgent;
import com.flyres.domain.user.Role;
import com.flyres.domain.user.User;
import com.flyres.repository.NewUser;
import com.flyres.repository.UserCredentials;
import java.time.LocalDateTime;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class SqliteUserRepositoryTest {

    private static final LocalDateTime CREATED = LocalDateTime.of(2026, 11, 16, 9, 30, 0);
    private static final PasswordHash HASH = new PasswordHash("hash", "salt");

    private DatabaseManager database;
    private SqliteUserRepository repository;

    @BeforeEach
    void setUp() {
        database = DatabaseManager.forTesting();
        repository = new SqliteUserRepository(database);
    }

    @AfterEach
    void tearDown() {
        database.close();
    }

    @Test
    void insert_newCustomer_returnsCustomerWithGeneratedId() {
        User saved = repository.insert(newUser("new@example.com", "403-555-0100"));

        assertInstanceOf(Customer.class, saved);
        assertTrue(saved.getId() > 0);
        assertEquals("new@example.com", saved.getEmail());
    }

    @Test
    void findCredentialsByEmail_afterInsert_returnsUserAndStoredHash() {
        User saved = repository.insert(newUser("new@example.com", "403-555-0100"));

        UserCredentials found = repository.findCredentialsByEmail("new@example.com").orElseThrow();

        assertEquals(saved, found.user());
        assertEquals("hash", found.password().hash());
        assertEquals("salt", found.password().salt());
        assertEquals(CREATED, found.user().getCreatedAt());
        assertEquals("403-555-0100", found.user().getPhone().orElseThrow());
    }

    @Test
    void findCredentialsByEmail_differentCase_findsUser() {
        repository.insert(newUser("new@example.com", null));

        assertTrue(repository.findCredentialsByEmail("NEW@Example.com").isPresent());
    }

    @Test
    void findCredentialsByEmail_unknownEmail_returnsEmpty() {
        assertTrue(repository.findCredentialsByEmail("nobody@example.com").isEmpty());
    }

    @Test
    void findById_afterInsert_returnsUserWithoutPhone() {
        User saved = repository.insert(newUser("new@example.com", null));

        User found = repository.findById(saved.getId()).orElseThrow();

        assertEquals(saved, found);
        assertTrue(found.getPhone().isEmpty());
    }

    @Test
    void findById_unknownId_returnsEmpty() {
        assertTrue(repository.findById(999).isEmpty());
    }

    @Test
    void existsByEmail_registeredInAnyCase_returnsTrue() {
        repository.insert(newUser("new@example.com", null));

        assertTrue(repository.existsByEmail("New@Example.com"));
        assertFalse(repository.existsByEmail("other@example.com"));
    }

    @Test
    void insert_duplicateEmail_throwsDataAccessException() {
        repository.insert(newUser("new@example.com", null));

        assertThrows(DataAccessException.class, () -> repository.insert(newUser("NEW@example.com", null)));
    }

    @Test
    void findCredentialsByEmail_seededAccounts_mapEachRoleToItsSubclass() {
        try (DatabaseManager seeded = DatabaseManager.forTestingWithSeedData()) {
            SqliteUserRepository users = new SqliteUserRepository(seeded);

            assertInstanceOf(Administrator.class, users.findCredentialsByEmail("admin@flyres.ca").orElseThrow().user());
            assertInstanceOf(FlightAgent.class, users.findCredentialsByEmail("agent@flyres.ca").orElseThrow().user());
            assertInstanceOf(Customer.class, users.findCredentialsByEmail("maya@example.com").orElseThrow().user());
        }
    }

    // ---------- searchCustomers (FLY-12) ----------

    /** Maya Patel, Omar Haddad (email has an underscore), Pat Zimmer (no phone), and staff "Pat Agent". */
    private void insertSearchPeople() {
        repository.insert(person(Role.CUSTOMER, "Maya", "Patel", "maya@example.com", "403-555-0142"));
        repository.insert(person(Role.CUSTOMER, "Omar", "Haddad", "o_haddad@example.com", "587-555-0199"));
        repository.insert(person(Role.CUSTOMER, "Pat", "Zimmer", "pz@example.com", null));
        repository.insert(person(Role.AGENT, "Pat", "Agent", "pat.agent@flyres.ca", "403-555-0100"));
    }

    @Test
    void searchCustomers_partialName_matchesFirstOrLastNameSortedByLastName() {
        insertSearchPeople();

        assertEquals(List.of("Maya Patel", "Pat Zimmer"), names(repository.searchCustomers("pat")));
    }

    @Test
    void searchCustomers_fullNameInAnyCase_findsCustomer() {
        insertSearchPeople();

        assertEquals(List.of("Maya Patel"), names(repository.searchCustomers("MAYA patel")));
    }

    @Test
    void searchCustomers_emailInOtherCase_findsCustomer() {
        insertSearchPeople();

        assertEquals(List.of("Maya Patel"), names(repository.searchCustomers("MAYA@EXAMPLE.COM")));
    }

    @Test
    void searchCustomers_phoneAsTyped_findsCustomerButNotWithoutDashes() {
        insertSearchPeople();

        assertEquals(List.of("Maya Patel"), names(repository.searchCustomers("403-555")));
        assertTrue(repository.searchCustomers("403555").isEmpty());
    }

    @Test
    void searchCustomers_staffMatch_isExcluded() {
        insertSearchPeople();

        assertTrue(repository.searchCustomers("flyres.ca").isEmpty());
        assertTrue(repository.searchCustomers("Agent").isEmpty());
    }

    @Test
    void searchCustomers_blankQuery_returnsEveryCustomerSorted() {
        insertSearchPeople();

        List<Customer> all = repository.searchCustomers("   ");

        assertEquals(List.of("Omar Haddad", "Maya Patel", "Pat Zimmer"), names(all));
        assertEquals(all, repository.searchCustomers(null));
    }

    @Test
    void searchCustomers_wildcardCharacters_matchLiterally() {
        insertSearchPeople();

        assertTrue(repository.searchCustomers("%").isEmpty());
        assertEquals(List.of("Omar Haddad"), names(repository.searchCustomers("_")));
        assertTrue(repository.searchCustomers("\\").isEmpty());
    }

    @Test
    void escapeLike_wildcardsAndEscape_areEscaped() {
        assertEquals("100\\%\\_a\\\\b", SqliteUserRepository.escapeLike("100%_a\\b"));
    }

    // ---------- existsByEmailExcluding, updateProfile (FLY-14) ----------

    @Test
    void existsByEmailExcluding_onlyOwnEmail_returnsFalse() {
        User maya = repository.insert(person(Role.CUSTOMER, "Maya", "Patel", "maya@example.com", null));

        assertFalse(repository.existsByEmailExcluding("MAYA@example.com", maya.getId()));
    }

    @Test
    void existsByEmailExcluding_emailOfAnotherUserInAnyCase_returnsTrue() {
        repository.insert(person(Role.CUSTOMER, "Maya", "Patel", "maya@example.com", null));
        User omar = repository.insert(person(Role.CUSTOMER, "Omar", "Haddad", "omar@example.com", null));

        assertTrue(repository.existsByEmailExcluding("Maya@Example.com", omar.getId()));
        assertFalse(repository.existsByEmailExcluding("nobody@example.com", omar.getId()));
    }

    @Test
    void updateProfile_existingUser_replacesDetailsAndKeepsPasswordRoleAndCreation() {
        User saved = repository.insert(person(Role.CUSTOMER, "Omar", "Haddad", "omar@example.com", "587-555-0199"));

        repository.updateProfile(saved.getId(), "Omar", "Haddad-Khan", "omar.k@example.com", null);

        User updated = repository.findById(saved.getId()).orElseThrow();
        assertEquals("Omar Haddad-Khan", updated.getFullName());
        assertEquals("omar.k@example.com", updated.getEmail());
        assertTrue(updated.getPhone().isEmpty());
        assertEquals(Role.CUSTOMER, updated.getRole());
        assertEquals(CREATED, updated.getCreatedAt());
        assertEquals("hash", repository.findCredentialsByEmail("omar.k@example.com").orElseThrow().password().hash());
        assertTrue(repository.findCredentialsByEmail("omar@example.com").isEmpty());
    }

    @Test
    void updateProfile_emailOfAnotherUser_throwsDataAccessException() {
        repository.insert(person(Role.CUSTOMER, "Maya", "Patel", "maya@example.com", null));
        User omar = repository.insert(person(Role.CUSTOMER, "Omar", "Haddad", "omar@example.com", null));

        assertThrows(DataAccessException.class,
                () -> repository.updateProfile(omar.getId(), "Omar", "Haddad", "maya@example.com", null));
    }

    private static List<String> names(List<Customer> customers) {
        return customers.stream().map(User::getFullName).toList();
    }

    @Test
    void updatePassword_existingUser_replacesHashAndSaltOnly() {
        User saved = repository.insert(newUser("new@example.com", "403-555-0100"));

        repository.updatePassword(saved.getId(), new PasswordHash("newhash", "newsalt"));

        UserCredentials credentials = repository.findCredentialsByEmail("new@example.com").orElseThrow();
        assertEquals("newhash", credentials.password().hash());
        assertEquals("newsalt", credentials.password().salt());
        assertEquals(saved, credentials.user());
    }

    private static NewUser person(Role role, String first, String last, String email, String phone) {
        return new NewUser(role, email, first, last, phone, HASH, CREATED);
    }

    private static NewUser newUser(String email, String phone) {
        return new NewUser(Role.CUSTOMER, email, "New", "Customer", phone, HASH, CREATED);
    }
}
