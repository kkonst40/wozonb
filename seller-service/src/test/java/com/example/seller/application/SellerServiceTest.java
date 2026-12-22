package com.example.seller.application;

import com.example.seller.domain.SellerEntity;
import com.example.seller.repository.SellerRepository;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class SellerServiceTest {

    private static final UUID SELLER_ID = UUID.fromString("77777777-7777-4777-8777-777777777777");
    private static final Instant NOW = Instant.parse("2026-12-10T12:00:00Z");
    private static final String PASSWORD = "secret123";
    private static final String PASSWORD_HASH =
            "$2y$12$a.qAkZoKHobS7EQLNLVUjO2uALdm/GdUsy42krsG7hwXV9rV3UU/i";

    private final SellerRepository sellerRepository = mock(SellerRepository.class);
    private final SimpleMeterRegistry meterRegistry = new SimpleMeterRegistry();
    private final PasswordEncoder passwordEncoder = new BCryptPasswordEncoder(4);
    private final SellerService sellerService = new SellerService(
            sellerRepository,
            passwordEncoder,
            new SellerMetrics(meterRegistry)
    );

    @Test
    void createsSellerWithNormalizedNameEmailAndHashedPassword() {
        when(sellerRepository.existsByEmail("alice@example.com")).thenReturn(false);
        when(sellerRepository.saveAndFlush(any(SellerEntity.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));

        SellerResult result = sellerService.create(
                new CreateSellerCommand("  Alice Shop  ", "  Alice@Example.COM  ", PASSWORD)
        );

        assertEquals("Alice Shop", result.name());
        assertEquals("alice@example.com", result.email());
        assertNotNull(result.sellerId());
        assertNotNull(result.createdAt());
        assertEquals(result.createdAt(), result.updatedAt());
        ArgumentCaptor<SellerEntity> captor = ArgumentCaptor.forClass(SellerEntity.class);
        verify(sellerRepository).saveAndFlush(captor.capture());
        SellerEntity saved = captor.getValue();
        assertEquals(result.sellerId(), saved.getSellerId());
        assertEquals("Alice Shop", saved.getName());
        assertEquals("alice@example.com", saved.getEmail());
        assertNotEquals(PASSWORD, saved.getPasswordHash());
        assertEquals(60, saved.getPasswordHash().length());
        assertTrue(passwordEncoder.matches(PASSWORD, saved.getPasswordHash()));
        assertEquals(0L, saved.getAuthVersion());
        assertEquals(1.0, meterRegistry.counter("sellers.created").count());
        assertEquals(0.0, meterRegistry.counter("sellers.updated").count());
    }

    @Test
    void acceptsBoundaryLengthsAfterTrimming() {
        String name = "  " + "a".repeat(200) + "  ";
        String email = "  " + "a".repeat(308) + "@Example.com  ";
        when(sellerRepository.saveAndFlush(any(SellerEntity.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));

        SellerResult result = sellerService.create(
                new CreateSellerCommand(name, email, PASSWORD)
        );

        assertEquals(200, result.name().length());
        assertEquals("a".repeat(308) + "@example.com", result.email());
        assertEquals(320, result.email().length());
    }

    @Test
    void rejectsDuplicateEmail() {
        when(sellerRepository.existsByEmail("alice@example.com")).thenReturn(true);

        assertThrows(
                DuplicateEmailException.class,
                () -> sellerService.create(
                        new CreateSellerCommand("Alice Shop", "alice@example.com", PASSWORD)
                )
        );
        verify(sellerRepository, never()).saveAndFlush(any());
        assertEquals(0.0, meterRegistry.counter("sellers.created").count());
    }

    @Test
    void mapsUniqueConstraintRaceOnCreateToDuplicateEmail() {
        when(sellerRepository.existsByEmail("alice@example.com")).thenReturn(false);
        when(sellerRepository.saveAndFlush(any(SellerEntity.class)))
                .thenThrow(new DataIntegrityViolationException("duplicate key"));

        assertThrows(
                DuplicateEmailException.class,
                () -> sellerService.create(
                        new CreateSellerCommand("Alice Shop", "alice@example.com", PASSWORD)
                )
        );
        assertEquals(0.0, meterRegistry.counter("sellers.created").count());
    }

    @Test
    void rejectsBlankName() {
        assertThrows(
                InvalidSellerException.class,
                () -> sellerService.create(
                        new CreateSellerCommand("   ", "alice@example.com", PASSWORD)
                )
        );
        verify(sellerRepository, never()).saveAndFlush(any());
    }

    @Test
    void rejectsNullName() {
        assertThrows(
                InvalidSellerException.class,
                () -> sellerService.create(
                        new CreateSellerCommand(null, "alice@example.com", PASSWORD)
                )
        );
        verify(sellerRepository, never()).saveAndFlush(any());
    }

    @Test
    void rejectsTooLongName() {
        assertThrows(
                InvalidSellerException.class,
                () -> sellerService.create(
                        new CreateSellerCommand("a".repeat(201), "alice@example.com", PASSWORD)
                )
        );
        verify(sellerRepository, never()).saveAndFlush(any());
    }

    @Test
    void rejectsInvalidEmail() {
        assertThrows(
                InvalidSellerException.class,
                () -> sellerService.create(
                        new CreateSellerCommand("Alice Shop", "not-an-email", PASSWORD)
                )
        );
        verify(sellerRepository, never()).existsByEmail(anyString());
        verify(sellerRepository, never()).saveAndFlush(any());
    }

    @Test
    void rejectsBlankEmail() {
        assertThrows(
                InvalidSellerException.class,
                () -> sellerService.create(
                        new CreateSellerCommand("Alice Shop", "   ", PASSWORD)
                )
        );
        verify(sellerRepository, never()).saveAndFlush(any());
    }

    @Test
    void rejectsNullEmail() {
        assertThrows(
                InvalidSellerException.class,
                () -> sellerService.create(
                        new CreateSellerCommand("Alice Shop", null, PASSWORD)
                )
        );
        verify(sellerRepository, never()).saveAndFlush(any());
    }

    @Test
    void rejectsTooLongEmail() {
        String email = "a".repeat(309) + "@example.com";

        assertThrows(
                InvalidSellerException.class,
                () -> sellerService.create(
                        new CreateSellerCommand("Alice Shop", email, PASSWORD)
                )
        );
        verify(sellerRepository, never()).saveAndFlush(any());
    }

    @Test
    void rejectsNullPassword() {
        assertRejectedPassword(null);
    }

    @Test
    void rejectsBlankPassword() {
        assertRejectedPassword("      ");
    }

    @Test
    void rejectsPasswordShorterThanSixCharacters() {
        assertRejectedPassword("12345");
    }

    @Test
    void rejectsPasswordLongerThan72Bytes() {
        assertRejectedPassword("a".repeat(73));
        assertRejectedPassword("я".repeat(37));
    }

    @Test
    void acceptsSixCharacterAnd72BytePasswordsWithoutTrimming() {
        when(sellerRepository.saveAndFlush(any(SellerEntity.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));

        String sixChars = "  ab  ";
        sellerService.create(new CreateSellerCommand("Shop One", "one@example.com", sixChars));
        ArgumentCaptor<SellerEntity> captor = ArgumentCaptor.forClass(SellerEntity.class);
        verify(sellerRepository).saveAndFlush(captor.capture());
        assertTrue(passwordEncoder.matches(sixChars, captor.getValue().getPasswordHash()));
        assertFalse(passwordEncoder.matches("ab", captor.getValue().getPasswordHash()));

        String seventyTwoBytes = "я".repeat(36);
        assertEquals(72, seventyTwoBytes.getBytes(java.nio.charset.StandardCharsets.UTF_8).length);
        sellerService.create(new CreateSellerCommand(
                "Shop Two",
                "two@example.com",
                seventyTwoBytes
        ));
    }

    @Test
    void findsSeller() {
        when(sellerRepository.findById(SELLER_ID)).thenReturn(Optional.of(seller()));

        SellerResult result = sellerService.get(SELLER_ID);

        assertEquals(SELLER_ID, result.sellerId());
        assertEquals("Demo Shop", result.name());
        assertEquals("demo@example.com", result.email());
        assertEquals(NOW, result.createdAt());
        assertEquals(NOW, result.updatedAt());
        assertEquals(1.0, meterRegistry.counter("sellers.lookup", "result", "found").count());
        assertEquals(0.0, meterRegistry.counter("sellers.lookup", "result", "not_found").count());
    }

    @Test
    void rejectsMissingSeller() {
        when(sellerRepository.findById(SELLER_ID)).thenReturn(Optional.empty());

        SellerNotFoundException exception = assertThrows(
                SellerNotFoundException.class,
                () -> sellerService.get(SELLER_ID)
        );
        assertEquals("Seller not found: " + SELLER_ID, exception.getMessage());
        assertEquals(
                1.0,
                meterRegistry.counter("sellers.lookup", "result", "not_found").count()
        );
        assertEquals(0.0, meterRegistry.counter("sellers.lookup", "result", "found").count());
    }

    @Test
    void findsSellerByNormalizedEmail() {
        when(sellerRepository.findByEmail("demo@example.com")).thenReturn(Optional.of(seller()));

        SellerResult result = sellerService.getByEmail("  DEMO@Example.com ");

        assertEquals(SELLER_ID, result.sellerId());
        assertEquals("demo@example.com", result.email());
        verify(sellerRepository).findByEmail("demo@example.com");
    }

    @Test
    void rejectsUnknownEmailLookup() {
        when(sellerRepository.findByEmail("missing@example.com")).thenReturn(Optional.empty());

        SellerNotFoundException exception = assertThrows(
                SellerNotFoundException.class,
                () -> sellerService.getByEmail("missing@example.com")
        );
        assertEquals("Seller not found for email: missing@example.com", exception.getMessage());
    }

    @Test
    void rejectsInvalidEmailLookup() {
        assertThrows(
                InvalidSellerException.class,
                () -> sellerService.getByEmail("  not-an-email  ")
        );
        verify(sellerRepository, never()).findByEmail(anyString());
    }

    @Test
    void updatesSellerWithoutChangingPasswordHashOrAuthVersion() {
        SellerEntity seller = seller();
        when(sellerRepository.findById(SELLER_ID)).thenReturn(Optional.of(seller));
        when(sellerRepository.existsByEmail("new@example.com")).thenReturn(false);
        when(sellerRepository.saveAndFlush(seller)).thenReturn(seller);

        SellerResult result = sellerService.update(
                SELLER_ID,
                new UpdateSellerCommand("  New Shop ", "  New@Example.com ")
        );

        assertEquals("New Shop", result.name());
        assertEquals("new@example.com", result.email());
        assertEquals(NOW, result.createdAt());
        assertNotEquals(NOW, result.updatedAt());
        assertTrue(result.updatedAt().isAfter(result.createdAt()));
        assertEquals("New Shop", seller.getName());
        assertEquals("new@example.com", seller.getEmail());
        assertEquals(PASSWORD_HASH, seller.getPasswordHash());
        assertEquals(0L, seller.getAuthVersion());
        assertEquals(1.0, meterRegistry.counter("sellers.updated").count());
    }

    @Test
    void allowsUpdateKeepingSameEmailIgnoringCase() {
        SellerEntity seller = seller();
        when(sellerRepository.findById(SELLER_ID)).thenReturn(Optional.of(seller));
        when(sellerRepository.saveAndFlush(seller)).thenReturn(seller);

        SellerResult result = sellerService.update(
                SELLER_ID,
                new UpdateSellerCommand(" Renamed Shop ", "  DEMO@Example.COM ")
        );

        assertEquals("Renamed Shop", result.name());
        assertEquals("demo@example.com", result.email());
        verify(sellerRepository, never()).existsByEmail(anyString());
        assertEquals(1.0, meterRegistry.counter("sellers.updated").count());
    }

    @Test
    void rejectsUpdateToExistingEmail() {
        when(sellerRepository.findById(SELLER_ID)).thenReturn(Optional.of(seller()));
        when(sellerRepository.existsByEmail("taken@example.com")).thenReturn(true);

        assertThrows(
                DuplicateEmailException.class,
                () -> sellerService.update(
                        SELLER_ID,
                        new UpdateSellerCommand("New Shop", "taken@example.com")
                )
        );
        verify(sellerRepository, never()).saveAndFlush(any());
        assertEquals(0.0, meterRegistry.counter("sellers.updated").count());
    }

    @Test
    void mapsUniqueConstraintRaceOnUpdateToDuplicateEmail() {
        SellerEntity seller = seller();
        when(sellerRepository.findById(SELLER_ID)).thenReturn(Optional.of(seller));
        when(sellerRepository.existsByEmail("new@example.com")).thenReturn(false);
        when(sellerRepository.saveAndFlush(seller))
                .thenThrow(new DataIntegrityViolationException("duplicate key"));

        assertThrows(
                DuplicateEmailException.class,
                () -> sellerService.update(
                        SELLER_ID,
                        new UpdateSellerCommand("New Shop", "new@example.com")
                )
        );
        assertEquals(0.0, meterRegistry.counter("sellers.updated").count());
    }

    @Test
    void rejectsUpdateOfMissingSeller() {
        when(sellerRepository.findById(SELLER_ID)).thenReturn(Optional.empty());

        SellerNotFoundException exception = assertThrows(
                SellerNotFoundException.class,
                () -> sellerService.update(
                        SELLER_ID,
                        new UpdateSellerCommand("New Shop", "new@example.com")
                )
        );
        assertEquals("Seller not found: " + SELLER_ID, exception.getMessage());
        verify(sellerRepository, never()).existsByEmail(anyString());
        verify(sellerRepository, never()).saveAndFlush(any());
        assertEquals(0.0, meterRegistry.counter("sellers.updated").count());
    }

    @Test
    void rejectsInvalidUpdateInput() {
        when(sellerRepository.findById(SELLER_ID)).thenReturn(Optional.of(seller()));

        assertThrows(
                InvalidSellerException.class,
                () -> sellerService.update(
                        SELLER_ID,
                        new UpdateSellerCommand("   ", "new@example.com")
                )
        );
        assertThrows(
                InvalidSellerException.class,
                () -> sellerService.update(
                        SELLER_ID,
                        new UpdateSellerCommand("New Shop", "not-an-email")
                )
        );
        verify(sellerRepository, never()).saveAndFlush(any());
        assertEquals(0.0, meterRegistry.counter("sellers.updated").count());
    }

    @Test
    void mapsListPage() {
        when(sellerRepository.findAll(any(PageRequest.class)))
                .thenReturn(new PageImpl<>(List.of(seller()), PageRequest.of(0, 20), 1));

        SellerPageResult result = sellerService.list(PageRequest.of(0, 20));

        assertEquals(1, result.items().size());
        SellerResult item = result.items().getFirst();
        assertEquals(SELLER_ID, item.sellerId());
        assertEquals("Demo Shop", item.name());
        assertEquals("demo@example.com", item.email());
        assertEquals(NOW, item.createdAt());
        assertEquals(NOW, item.updatedAt());
        assertEquals(0, result.page());
        assertEquals(20, result.size());
        assertEquals(1, result.totalElements());
        assertEquals(1, result.totalPages());
        verify(sellerRepository).findAll(PageRequest.of(0, 20));
    }

    private void assertRejectedPassword(String password) {
        assertThrows(
                InvalidSellerException.class,
                () -> sellerService.create(
                        new CreateSellerCommand("Alice Shop", "alice@example.com", password)
                )
        );
        verify(sellerRepository, never()).existsByEmail(anyString());
        verify(sellerRepository, never()).saveAndFlush(any());
    }

    private SellerEntity seller() {
        return new SellerEntity(
                SELLER_ID,
                "Demo Shop",
                "demo@example.com",
                PASSWORD_HASH,
                NOW
        );
    }
}
