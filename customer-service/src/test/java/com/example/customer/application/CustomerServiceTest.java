package com.example.customer.application;

import com.example.customer.domain.CustomerEntity;
import com.example.customer.repository.CustomerRefreshSessionRepository;
import com.example.customer.repository.CustomerRepository;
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
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class CustomerServiceTest {

    private static final UUID CUSTOMER_ID = UUID.fromString("44444444-4444-4444-4444-444444444444");
    private static final Instant NOW = Instant.parse("2026-12-10T12:00:00Z");
    private static final String PASSWORD = "secret123";

    private final CustomerRepository customerRepository = mock(CustomerRepository.class);
    private final CustomerRefreshSessionRepository sessionRepository =
            mock(CustomerRefreshSessionRepository.class);
    private final PasswordEncoder passwordEncoder = new BCryptPasswordEncoder(4);
    private final SimpleMeterRegistry meterRegistry = new SimpleMeterRegistry();
    private final CustomerService customerService = new CustomerService(
            customerRepository,
            sessionRepository,
            passwordEncoder,
            new CustomerMetrics(meterRegistry)
    );

    @Test
    void createsCustomerWithNormalizedEmailAndName() {
        when(customerRepository.existsByEmail("alice@example.com")).thenReturn(false);
        when(customerRepository.saveAndFlush(any(CustomerEntity.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));

        CustomerResult result = customerService.create(
                new CreateCustomerCommand("  Alice@Example.COM  ", "  Alice  ", PASSWORD)
        );

        assertEquals("alice@example.com", result.email());
        assertEquals("Alice", result.name());
        assertEquals(1.0, meterRegistry.counter("customers.created").count());
    }

    @Test
    void createsCustomerWithBcryptHashOfUntrimmedPassword() {
        when(customerRepository.existsByEmail("alice@example.com")).thenReturn(false);
        when(customerRepository.saveAndFlush(any(CustomerEntity.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));

        customerService.create(
                new CreateCustomerCommand("alice@example.com", "Alice", "  ab  ")
        );

        ArgumentCaptor<CustomerEntity> captor = ArgumentCaptor.forClass(CustomerEntity.class);
        verify(customerRepository).saveAndFlush(captor.capture());
        CustomerEntity saved = captor.getValue();
        assertNotEquals("  ab  ", saved.getPasswordHash());
        assertTrue(saved.getPasswordHash().startsWith("$2"));
        assertTrue(passwordEncoder.matches("  ab  ", saved.getPasswordHash()));
        assertEquals(0L, saved.getAuthVersion());
    }

    @Test
    void rejectsDuplicateEmail() {
        when(customerRepository.existsByEmail("alice@example.com")).thenReturn(true);

        DuplicateEmailException exception = assertThrows(
                DuplicateEmailException.class,
                () -> customerService.create(
                        new CreateCustomerCommand("alice@example.com", "Alice", PASSWORD)
                )
        );

        assertEquals("Customer with email already exists: alice@example.com", exception.getMessage());
        verify(customerRepository, never()).saveAndFlush(any());
        assertEquals(0.0, meterRegistry.counter("customers.created").count());
    }

    @Test
    void translatesUniqueConstraintRaceOnCreateToDuplicateEmail() {
        when(customerRepository.existsByEmail("alice@example.com")).thenReturn(false);
        when(customerRepository.saveAndFlush(any(CustomerEntity.class)))
                .thenThrow(new DataIntegrityViolationException("duplicate"));

        DuplicateEmailException exception = assertThrows(
                DuplicateEmailException.class,
                () -> customerService.create(
                        new CreateCustomerCommand("alice@example.com", "Alice", PASSWORD)
                )
        );

        assertEquals("Customer with email already exists: alice@example.com", exception.getMessage());
        assertEquals(0.0, meterRegistry.counter("customers.created").count());
    }

    @Test
    void rejectsInvalidEmail() {
        assertThrows(
                InvalidCustomerException.class,
                () -> customerService.create(
                        new CreateCustomerCommand("not-an-email", "Alice", PASSWORD)
                )
        );
    }

    @Test
    void rejectsMissingEmailWithRequiredMessage() {
        InvalidCustomerException nullEmail = assertThrows(
                InvalidCustomerException.class,
                () -> customerService.create(new CreateCustomerCommand(null, "Alice", PASSWORD))
        );
        InvalidCustomerException blankEmail = assertThrows(
                InvalidCustomerException.class,
                () -> customerService.create(new CreateCustomerCommand("   ", "Alice", PASSWORD))
        );

        assertEquals("email is required", nullEmail.getMessage());
        assertEquals("email is required", blankEmail.getMessage());
        verifyNoInteractions(customerRepository);
        assertEquals(0.0, meterRegistry.counter("customers.created").count());
    }

    @Test
    void rejectsEmailLocalPartAndDomainExceedingLengthLimits() {
        String longLocal = "a".repeat(65) + "@example.com";
        InvalidCustomerException localException = assertThrows(
                InvalidCustomerException.class,
                () -> customerService.create(
                        new CreateCustomerCommand(longLocal, "Alice", PASSWORD)
                )
        );
        assertEquals(
                "email local part must not exceed 64 characters",
                localException.getMessage()
        );

        String longDomain = "a@"
                + "b".repeat(63) + "."
                + "c".repeat(63) + "."
                + "d".repeat(63) + "."
                + "e".repeat(63) + ".co";
        InvalidCustomerException domainException = assertThrows(
                InvalidCustomerException.class,
                () -> customerService.create(
                        new CreateCustomerCommand(longDomain, "Alice", PASSWORD)
                )
        );
        assertEquals(
                "email domain must not exceed 255 characters",
                domainException.getMessage()
        );
        verifyNoInteractions(customerRepository);
    }

    @Test
    void rejectsNullBlankShortAndTooLongPasswords() {
        List<String> invalidPasswords = List.of(
                "12345",
                "      ",
                "a".repeat(73),
                "é".repeat(37)
        );
        InvalidCustomerException nullPassword = assertThrows(
                InvalidCustomerException.class,
                () -> customerService.create(
                        new CreateCustomerCommand("alice@example.com", "Alice", null)
                )
        );
        assertEquals("password is required", nullPassword.getMessage());

        for (String password : invalidPasswords) {
            assertThrows(
                    InvalidCustomerException.class,
                    () -> customerService.create(
                            new CreateCustomerCommand("alice@example.com", "Alice", password)
                    ),
                    "Expected invalid password of length " + password.length()
            );
        }
        verifyNoInteractions(customerRepository);
        assertEquals(0.0, meterRegistry.counter("customers.created").count());
    }

    @Test
    void acceptsPasswordBoundariesInCharactersAndUtf8Bytes() {
        when(customerRepository.existsByEmail(any(String.class))).thenReturn(false);
        when(customerRepository.saveAndFlush(any(CustomerEntity.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));

        List<String> validPasswords = List.of(
                "abcdef",
                "a".repeat(72),
                "  ab  ",
                "é".repeat(36)
        );
        for (String password : validPasswords) {
            CustomerResult result = customerService.create(
                    new CreateCustomerCommand("alice@example.com", "Alice", password)
            );
            assertEquals("alice@example.com", result.email());
        }
    }

    @Test
    void acceptsValidEmailsAfterTrimAndLowercase() {
        when(customerRepository.existsByEmail(any(String.class))).thenReturn(false);
        when(customerRepository.saveAndFlush(any(CustomerEntity.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));

        List<String> validEmails = List.of(
                "alice@example.com",
                "alice+tag@example.com",
                "first.last@sub.example.co.uk",
                "user_name-123@example-domain.com",
                "a@b.co"
        );

        for (String input : validEmails) {
            CustomerResult result = customerService.create(
                    new CreateCustomerCommand("  " + input.toUpperCase() + "  ", "Alice", PASSWORD)
            );
            assertEquals(input, result.email());
        }
    }

    @Test
    void rejectsMalformedEmails() {
        List<String> invalidEmails = List.of(
                "not-an-email",
                "a@b..com",
                "a@b.c.",
                "a@.com",
                "a@b",
                "a@b.c",
                "a@-b.com",
                "a@b-.com",
                ".a@b.com",
                "a.@b.com",
                "a..b@c.com",
                "a b@c.com",
                "a@b c.com",
                "a@@b.com",
                "a@b_c.com",
                "a@b.com.",
                "a".repeat(65) + "@example.com"
        );

        for (String email : invalidEmails) {
            assertThrows(
                    InvalidCustomerException.class,
                    () -> customerService.create(
                            new CreateCustomerCommand(email, "Alice", PASSWORD)
                    ),
                    "Expected invalid email: " + email
            );
        }
    }

    @Test
    void validatesEmailAndNameLengthsAfterTrim() {
        when(customerRepository.existsByEmail(any(String.class))).thenReturn(false);
        when(customerRepository.saveAndFlush(any(CustomerEntity.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));

        String boundaryEmail = boundaryEmail();
        assertEquals(320, boundaryEmail.length());
        CustomerResult created = customerService.create(
                new CreateCustomerCommand(
                        "  " + boundaryEmail + "  ",
                        "  " + "n".repeat(200) + "  ",
                        PASSWORD
                )
        );
        assertEquals(boundaryEmail, created.email());
        assertEquals("n".repeat(200), created.name());

        assertThrows(
                InvalidCustomerException.class,
                () -> customerService.create(
                        new CreateCustomerCommand("  " + boundaryEmail + "x  ", "Alice", PASSWORD)
                )
        );
        assertThrows(
                InvalidCustomerException.class,
                () -> customerService.create(
                        new CreateCustomerCommand(
                                boundaryEmail,
                                "  " + "n".repeat(201) + "  ",
                                PASSWORD
                        )
                )
        );
        assertThrows(
                InvalidCustomerException.class,
                () -> customerService.create(new CreateCustomerCommand("   ", "Alice", PASSWORD))
        );
    }

    @Test
    void validatesUpdateLengthsAfterTrim() {
        CustomerEntity customer = customer();
        when(customerRepository.findById(CUSTOMER_ID)).thenReturn(Optional.of(customer));
        when(customerRepository.existsByEmail(any(String.class))).thenReturn(false);
        when(customerRepository.saveAndFlush(customer)).thenReturn(customer);

        String boundaryEmail = boundaryEmail();
        CustomerResult result = customerService.update(
                CUSTOMER_ID,
                new UpdateCustomerCommand("  " + boundaryEmail + "  ", "  " + "u".repeat(200) + "  ")
        );

        assertEquals(boundaryEmail, result.email());
        assertEquals("u".repeat(200), result.name());

        assertThrows(
                InvalidCustomerException.class,
                () -> customerService.update(
                        CUSTOMER_ID,
                        new UpdateCustomerCommand("  " + boundaryEmail + "x  ", "Name")
                )
        );
        assertThrows(
                InvalidCustomerException.class,
                () -> customerService.update(
                        CUSTOMER_ID,
                        new UpdateCustomerCommand("new@example.com", "  " + "u".repeat(201) + "  ")
                )
        );
    }

    @Test
    void returnsNullNameForBlankInput() {
        when(customerRepository.existsByEmail("alice@example.com")).thenReturn(false);
        when(customerRepository.saveAndFlush(any(CustomerEntity.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));

        CustomerResult result = customerService.create(
                new CreateCustomerCommand("alice@example.com", "   ", PASSWORD)
        );

        assertNull(result.name());
    }

    @Test
    void findsCustomer() {
        when(customerRepository.findById(CUSTOMER_ID)).thenReturn(Optional.of(customer()));

        CustomerResult result = customerService.get(CUSTOMER_ID);

        assertEquals(CUSTOMER_ID, result.customerId());
        assertEquals("demo@example.com", result.email());
        assertEquals(1.0, meterRegistry.counter("customers.lookup", "result", "found").count());
    }

    @Test
    void rejectsMissingCustomer() {
        when(customerRepository.findById(CUSTOMER_ID)).thenReturn(Optional.empty());

        assertThrows(CustomerNotFoundException.class, () -> customerService.get(CUSTOMER_ID));
        assertEquals(
                1.0,
                meterRegistry.counter("customers.lookup", "result", "not_found").count()
        );
    }

    @Test
    void findsCustomerByNormalizedEmail() {
        CustomerEntity customer = new CustomerEntity(
                CUSTOMER_ID,
                "alice@example.com",
                "Alice",
                "password-hash",
                NOW
        );
        when(customerRepository.findByEmail("alice@example.com")).thenReturn(Optional.of(customer));

        CustomerResult result = customerService.getByEmail("  ALICE@Example.COM  ");

        assertEquals(CUSTOMER_ID, result.customerId());
        assertEquals("alice@example.com", result.email());
        assertEquals("Alice", result.name());
        assertEquals(1.0, meterRegistry.counter("customers.lookup", "result", "found").count());
    }

    @Test
    void rejectsMissingCustomerLookupByEmail() {
        when(customerRepository.findByEmail("missing@example.com")).thenReturn(Optional.empty());

        CustomerNotFoundException exception = assertThrows(
                CustomerNotFoundException.class,
                () -> customerService.getByEmail("  Missing@Example.com  ")
        );

        assertEquals("Customer not found for email: missing@example.com", exception.getMessage());
        assertEquals(
                1.0,
                meterRegistry.counter("customers.lookup", "result", "not_found").count()
        );
    }

    @Test
    void rejectsInvalidEmailOnLookupWithoutQueryingRepository() {
        assertThrows(InvalidCustomerException.class, () -> customerService.getByEmail("not-an-email"));
        verifyNoInteractions(customerRepository);
        assertEquals(
                0.0,
                meterRegistry.counter("customers.lookup", "result", "not_found").count()
        );
    }

    @Test
    void updatesCustomer() {
        CustomerEntity customer = customer();
        when(customerRepository.findById(CUSTOMER_ID)).thenReturn(Optional.of(customer));
        when(customerRepository.existsByEmail("new@example.com")).thenReturn(false);
        when(customerRepository.saveAndFlush(customer)).thenReturn(customer);

        CustomerResult result = customerService.update(
                CUSTOMER_ID,
                new UpdateCustomerCommand("  New@Example.com ", "  New Name ")
        );

        assertEquals("new@example.com", result.email());
        assertEquals("New Name", result.name());
        assertEquals(NOW, result.createdAt());
        assertEquals(1.0, meterRegistry.counter("customers.updated").count());
    }

    @Test
    void updateDoesNotChangePasswordHashOrAuthVersion() {
        CustomerEntity customer = customer();
        customer.changePassword("new-hash", NOW.plusSeconds(1));
        when(customerRepository.findById(CUSTOMER_ID)).thenReturn(Optional.of(customer));
        when(customerRepository.existsByEmail("new@example.com")).thenReturn(false);
        when(customerRepository.saveAndFlush(customer)).thenReturn(customer);

        customerService.update(
                CUSTOMER_ID,
                new UpdateCustomerCommand("new@example.com", "New Name")
        );

        assertEquals("new-hash", customer.getPasswordHash());
        assertEquals(1L, customer.getAuthVersion());
    }

    @Test
    void updatesCustomerKeepingSameEmailWithoutDuplicateCheck() {
        CustomerEntity customer = customer();
        when(customerRepository.findById(CUSTOMER_ID)).thenReturn(Optional.of(customer));
        when(customerRepository.saveAndFlush(customer)).thenReturn(customer);

        CustomerResult result = customerService.update(
                CUSTOMER_ID,
                new UpdateCustomerCommand("  DEMO@Example.com  ", "  Renamed  ")
        );

        assertEquals("demo@example.com", result.email());
        assertEquals("Renamed", result.name());
        verify(customerRepository, never()).existsByEmail(any(String.class));
        assertEquals(1.0, meterRegistry.counter("customers.updated").count());
    }

    @Test
    void clearsNameWhenUpdateNameIsBlank() {
        CustomerEntity customer = customer();
        when(customerRepository.findById(CUSTOMER_ID)).thenReturn(Optional.of(customer));
        when(customerRepository.saveAndFlush(customer)).thenReturn(customer);

        CustomerResult result = customerService.update(
                CUSTOMER_ID,
                new UpdateCustomerCommand("demo@example.com", "   ")
        );

        assertNull(result.name());
    }

    @Test
    void rejectsUpdateForMissingCustomer() {
        when(customerRepository.findById(CUSTOMER_ID)).thenReturn(Optional.empty());

        assertThrows(
                CustomerNotFoundException.class,
                () -> customerService.update(
                        CUSTOMER_ID,
                        new UpdateCustomerCommand("new@example.com", "Name")
                )
        );
        verify(customerRepository, never()).existsByEmail(any(String.class));
        assertEquals(0.0, meterRegistry.counter("customers.updated").count());
    }

    @Test
    void rejectsUpdateToExistingEmail() {
        when(customerRepository.findById(CUSTOMER_ID)).thenReturn(Optional.of(customer()));
        when(customerRepository.existsByEmail("taken@example.com")).thenReturn(true);

        assertThrows(
                DuplicateEmailException.class,
                () -> customerService.update(
                        CUSTOMER_ID,
                        new UpdateCustomerCommand("taken@example.com", "Name")
                )
        );
        verify(customerRepository, never()).saveAndFlush(any());
        assertEquals(0.0, meterRegistry.counter("customers.updated").count());
    }

    @Test
    void translatesUniqueConstraintRaceOnUpdateToDuplicateEmail() {
        CustomerEntity customer = customer();
        when(customerRepository.findById(CUSTOMER_ID)).thenReturn(Optional.of(customer));
        when(customerRepository.existsByEmail("taken@example.com")).thenReturn(false);
        when(customerRepository.saveAndFlush(customer))
                .thenThrow(new DataIntegrityViolationException("duplicate"));

        DuplicateEmailException exception = assertThrows(
                DuplicateEmailException.class,
                () -> customerService.update(
                        CUSTOMER_ID,
                        new UpdateCustomerCommand("taken@example.com", "Name")
                )
        );

        assertEquals("Customer with email already exists: taken@example.com", exception.getMessage());
        assertEquals(0.0, meterRegistry.counter("customers.updated").count());
    }

    @Test
    void mapsListPage() {
        when(customerRepository.findAll(any(PageRequest.class)))
                .thenReturn(new PageImpl<>(List.of(customer()), PageRequest.of(0, 20), 1));

        CustomerPageResult result = customerService.list(PageRequest.of(0, 20));

        assertEquals(1, result.items().size());
        assertEquals(CUSTOMER_ID, result.items().getFirst().customerId());
        assertEquals("demo@example.com", result.items().getFirst().email());
        assertEquals(0, result.page());
        assertEquals(20, result.size());
        assertEquals(1, result.totalElements());
        assertEquals(1, result.totalPages());
    }

    private CustomerEntity customer() {
        return new CustomerEntity(CUSTOMER_ID, "demo@example.com", "Demo", "password-hash", NOW);
    }

    private String boundaryEmail() {
        String local = "a".repeat(64);
        String domain = String.join(
                ".",
                "b".repeat(63),
                "c".repeat(63),
                "d".repeat(63),
                "e".repeat(63)
        );
        return local + "@" + domain;
    }
}
