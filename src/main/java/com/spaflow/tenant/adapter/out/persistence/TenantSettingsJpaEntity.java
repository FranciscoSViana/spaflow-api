
package com.spaflow.tenant.adapter.out.persistence;

import com.spaflow.tenant.domain.model.PaymentPolicy;
import com.spaflow.tenant.domain.model.TenantSettings;
import jakarta.persistence.*;
import org.hibernate.annotations.JdbcTypeCode;

import java.sql.Types;
import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "tenant_settings")
public class TenantSettingsJpaEntity {

    @Id
    @Column(name = "tenant_id", nullable = false)
    private UUID tenantId;

    @Column(name = "public_name", nullable = false, length = 150)
    private String publicName;

    @Column(name = "logo_url", columnDefinition = "text")
    private String logoUrl;

    @JdbcTypeCode(Types.CHAR)
    @Column(
            name = "primary_color",
            columnDefinition = "char(7)",
            length = 7
    )
    private String primaryColor;

    @JdbcTypeCode(Types.CHAR)
    @Column(
            name = "secondary_color",
            columnDefinition = "char(7)",
            length = 7
    )
    private String secondaryColor;

    @Column(name = "whatsapp_phone", length = 20)
    private String whatsappPhone;

    @Column(name = "contact_email", length = 254)
    private String contactEmail;

    @Enumerated(EnumType.STRING)
    @Column(name = "payment_policy", nullable = false, length = 20)
    private PaymentPolicy paymentPolicy;

    @Column(name = "pending_ttl_minutes", nullable = false)
    private int pendingTtlMinutes;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    protected TenantSettingsJpaEntity() {
    }

    public TenantSettingsJpaEntity(TenantSettings settings) {
        this.tenantId = settings.tenantId();
        update(settings);
    }

    public void update(TenantSettings settings) {
        this.publicName = settings.publicName();
        this.logoUrl = settings.logoUrl();
        this.primaryColor = settings.primaryColor();
        this.secondaryColor = settings.secondaryColor();
        this.whatsappPhone = settings.whatsappPhone();
        this.contactEmail = settings.contactEmail();
        this.paymentPolicy = settings.paymentPolicy();
        this.pendingTtlMinutes = settings.pendingTtlMinutes();
        this.updatedAt = Instant.now();
    }

    public TenantSettings toDomain() {
        return new TenantSettings(
                tenantId,
                publicName,
                logoUrl,
                primaryColor,
                secondaryColor,
                whatsappPhone,
                contactEmail,
                paymentPolicy,
                pendingTtlMinutes
        );
    }

    public UUID getTenantId() {
        return tenantId;
    }
}
