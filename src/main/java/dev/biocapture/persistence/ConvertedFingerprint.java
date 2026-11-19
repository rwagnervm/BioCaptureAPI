package dev.biocapture.persistence;

import io.quarkus.hibernate.orm.panache.PanacheEntity;
import jakarta.persistence.Entity;
import jakarta.persistence.Lob;
import jakarta.persistence.Table;
import jakarta.persistence.Column;
import java.time.LocalDateTime;

@Entity
@Table(name = "converted_fingerprints")
public class ConvertedFingerprint extends PanacheEntity {
    
    @Column(name = "original_image")
    public byte[] originalImage;
    
    @Column(name = "wsq_image")
    public byte[] wsqImage;
    
    public String version;
    public String status;
    @Column(name = "error_message")
    public String errorMessage;
    @Column(name = "created_at")
    public LocalDateTime createdAt;

    public ConvertedFingerprint() {}
}
