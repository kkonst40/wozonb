package com.example.seller.application;

import com.example.seller.domain.SellerEntity;
import com.example.seller.repository.SellerRepository;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.UUID;

@Service
public class SellerService {

    private final SellerRepository sellerRepository;
    private final PasswordEncoder passwordEncoder;
    private final SellerMetrics metrics;

    public SellerService(
            SellerRepository sellerRepository,
            PasswordEncoder passwordEncoder,
            SellerMetrics metrics
    ) {
        this.sellerRepository = sellerRepository;
        this.passwordEncoder = passwordEncoder;
        this.metrics = metrics;
    }

    @Transactional(readOnly = true)
    public SellerResult get(UUID sellerId) {
        SellerEntity seller = sellerRepository.findById(sellerId).orElse(null);
        if (seller == null) {
            metrics.lookupNotFound();
            throw new SellerNotFoundException(sellerId);
        }
        metrics.lookupFound();
        return toResult(seller);
    }

    @Transactional(readOnly = true)
    public SellerResult getByEmail(String rawEmail) {
        String email = SellerValidation.normalizeEmail(rawEmail);
        SellerEntity seller = sellerRepository.findByEmail(email).orElse(null);
        if (seller == null) {
            throw new SellerNotFoundException("Seller not found for email: " + email);
        }
        return toResult(seller);
    }

    @Transactional(readOnly = true)
    public SellerPageResult list(Pageable pageable) {
        Page<SellerEntity> page = sellerRepository.findAll(pageable);
        return new SellerPageResult(
                page.getContent().stream()
                        .map(this::toResult)
                        .toList(),
                page.getNumber(),
                page.getSize(),
                page.getTotalElements(),
                page.getTotalPages()
        );
    }

    @Transactional
    public SellerResult create(CreateSellerCommand command) {
        String name = SellerValidation.normalizeName(command.name());
        String email = SellerValidation.normalizeEmail(command.email());
        SellerValidation.validateNewPassword(command.password());
        if (sellerRepository.existsByEmail(email)) {
            throw new DuplicateEmailException(email);
        }

        Instant now = Instant.now();
        SellerEntity seller = new SellerEntity(
                UUID.randomUUID(),
                name,
                email,
                passwordEncoder.encode(command.password()),
                now
        );
        try {
            sellerRepository.saveAndFlush(seller);
        } catch (DataIntegrityViolationException exception) {
            throw new DuplicateEmailException(email);
        }
        metrics.created();
        return toResult(seller);
    }

    @Transactional
    public SellerResult update(UUID sellerId, UpdateSellerCommand command) {
        SellerEntity seller = sellerRepository.findById(sellerId)
                .orElseThrow(() -> new SellerNotFoundException(sellerId));
        String name = SellerValidation.normalizeName(command.name());
        String email = SellerValidation.normalizeEmail(command.email());
        if (!seller.getEmail().equals(email) && sellerRepository.existsByEmail(email)) {
            throw new DuplicateEmailException(email);
        }

        seller.update(name, email, Instant.now());
        try {
            sellerRepository.saveAndFlush(seller);
        } catch (DataIntegrityViolationException exception) {
            throw new DuplicateEmailException(email);
        }
        metrics.updated();
        return toResult(seller);
    }

    private SellerResult toResult(SellerEntity seller) {
        return new SellerResult(
                seller.getSellerId(),
                seller.getName(),
                seller.getEmail(),
                seller.getCreatedAt(),
                seller.getUpdatedAt()
        );
    }
}
