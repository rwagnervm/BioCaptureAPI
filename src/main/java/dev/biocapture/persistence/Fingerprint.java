package dev.biocapture.persistence;

import java.time.OffsetDateTime;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.Id;
import jakarta.persistence.IdClass;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;

@Entity
@Table(name = "fingerprints")
@IdClass(FingerprintId.class)
public class Fingerprint {
    @Id
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "person_id", nullable = false)
    public Person person;

    @Id
    @Column(name = "position_id", nullable = false)
    public Short positionId;

    @Column(name = "image_bytes", nullable = false, columnDefinition = "bytea")
    public byte[] imageBytes;

    @Column(name = "image_format", nullable = false, length = 3)
    public String imageFormat;

    @Column(name = "template_bytes", columnDefinition = "bytea")
    public byte[] templateBytes;

    @Column(name = "created_at", nullable = false, insertable = false, updatable = false)
    public OffsetDateTime createdAt;

    @Column(name = "updated_at", nullable = false, insertable = false)
    public OffsetDateTime updatedAt;
}