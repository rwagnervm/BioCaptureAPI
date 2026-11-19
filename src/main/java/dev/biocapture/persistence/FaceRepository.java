package dev.biocapture.persistence;

import java.sql.Array;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.sql.Types;
import java.util.Optional;

import javax.sql.DataSource;

import dev.biocapture.config.FaceConfig;
import dev.biocapture.error.ApiException;
import dev.biocapture.face.PreparedFace;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.ws.rs.core.Response;

@ApplicationScoped
public class FaceRepository {
    private final DataSource dataSource;
    private final FaceConfig config;

    public FaceRepository(DataSource dataSource, FaceConfig config) {
        this.dataSource = dataSource;
        this.config = config;
    }

    public long insert(long personId, PreparedFace face) {
        try (var connection = dataSource.getConnection()) {
            var contractId = activeContractId(connection);
            var faceId = insertFace(connection, personId, face);
            insertEmbedding(connection, faceId, contractId, face.embedding().values());
            return faceId;
        } catch (SQLException exception) {
            throw new IllegalStateException("Falha ao persistir face", exception);
        }
    }

    public Optional<FaceSearchCandidate> nearest(float[] probe) {
        var sql = """
                SELECT f.id, p.public_identifier, p.name, e.embedding::real[],
                       e.embedding <=> CAST(? AS vector) AS distance
                FROM face_embeddings e
                JOIN faces f ON f.id = e.face_id
                JOIN people p ON p.id = f.person_id
                JOIN face_model_contracts c ON c.id = e.contract_id
                WHERE c.active = TRUE AND c.purpose = 'identification'
                  AND c.model_id = ? AND c.model_digest = ? AND c.preprocessing_version = ?
                ORDER BY e.embedding <=> CAST(? AS vector), f.id
                LIMIT 1
                """;
        var vector = vectorLiteral(probe);
        try (var connection = dataSource.getConnection();
                var statement = connection.prepareStatement(sql)) {
            statement.setString(1, vector);
            statement.setString(2, config.modelId());
            statement.setString(3, config.modelDigest());
            statement.setString(4, config.preprocessingVersion());
            statement.setString(5, vector);
            try (var result = statement.executeQuery()) {
                return result.next() ? Optional.of(map(result)) : Optional.empty();
            }
        } catch (SQLException exception) {
            throw new IllegalStateException("Falha na busca vetorial facial", exception);
        }
    }

    public Optional<FaceSearchCandidate> findBySha256(String sha256) {
        var sql = """
                SELECT f.id, p.public_identifier, p.name
                FROM faces f
                JOIN people p ON p.id = f.person_id
                WHERE f.image_sha256 = ?
                LIMIT 1
                """;
        try (var connection = dataSource.getConnection();
                var statement = connection.prepareStatement(sql)) {
            statement.setString(1, sha256);
            try (var result = statement.executeQuery()) {
                if (result.next()) {
                    return Optional.of(new FaceSearchCandidate(
                            result.getLong(1),
                            result.getString(2),
                            result.getString(3),
                            new float[0],
                            0.0));
                }
                return Optional.empty();
            }
        } catch (SQLException exception) {
            throw new IllegalStateException("Falha ao consultar duplicidade por hash de face", exception);
        }
    }

    private long activeContractId(Connection connection) throws SQLException {
        var sql = """
                SELECT id FROM face_model_contracts
                WHERE active = TRUE AND purpose = 'identification'
                  AND model_id = ? AND model_digest = ? AND preprocessing_version = ?
                """;
        try (var statement = connection.prepareStatement(sql)) {
            statement.setString(1, config.modelId());
            statement.setString(2, config.modelDigest());
            statement.setString(3, config.preprocessingVersion());
            try (var result = statement.executeQuery()) {
                if (!result.next()) {
                    throw new ApiException(Response.Status.SERVICE_UNAVAILABLE,
                            "Contrato facial ativo não configurado");
                }
                return result.getLong(1);
            }
        }
    }

    private long insertFace(Connection connection, long personId, PreparedFace face) throws SQLException {
        var sql = """
                INSERT INTO faces (person_id, image_bytes, image_format, image_sha256, detection_score,
                                   image_width, image_height, box_x, box_y, box_width, box_height,
                                   aligned_image, pose_yaw, pose_pitch, pose_roll, sharpness, brightness,
                                   liveness_score)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                """;
        var embedding = face.embedding();
        var quality = embedding.quality();
        try (var statement = connection.prepareStatement(sql, Statement.RETURN_GENERATED_KEYS)) {
            statement.setLong(1, personId);
            statement.setBytes(2, face.imageBytes());
            statement.setString(3, face.imageFormat());
            statement.setString(4, face.imageSha256());
            statement.setFloat(5, (float) embedding.detectionScore());
            if (quality == null) {
                for (int index = 6; index <= 11; index++) {
                    statement.setNull(index, Types.INTEGER);
                }
                for (int index = 13; index <= 17; index++) {
                    statement.setNull(index, Types.REAL);
                }
            } else {
                statement.setInt(6, quality.imageWidth());
                statement.setInt(7, quality.imageHeight());
                statement.setInt(8, quality.faceBox().x());
                statement.setInt(9, quality.faceBox().y());
                statement.setInt(10, quality.faceBox().width());
                statement.setInt(11, quality.faceBox().height());
                statement.setFloat(13, (float) quality.pose().yaw());
                statement.setFloat(14, (float) quality.pose().pitch());
                statement.setFloat(15, (float) quality.pose().roll());
                statement.setFloat(16, (float) quality.sharpness());
                statement.setFloat(17, (float) quality.brightness());
            }
            var aligned = embedding.alignedFace();
            if (aligned == null) {
                statement.setNull(12, Types.BINARY);
            } else {
                statement.setBytes(12, aligned);
            }
            if (embedding.livenessScore() == null) {
                statement.setNull(18, Types.REAL);
            } else {
                statement.setFloat(18, embedding.livenessScore().floatValue());
            }
            statement.executeUpdate();
            try (var keys = statement.getGeneratedKeys()) {
                if (!keys.next()) {
                    throw new SQLException("Face ID não retornado");
                }
                return keys.getLong(1);
            }
        }
    }

    private void insertEmbedding(Connection connection, long faceId, long contractId, float[] embedding)
            throws SQLException {
        var sql = """
                INSERT INTO face_embeddings (face_id, contract_id, embedding, embedding_norm)
                VALUES (?, ?, CAST(? AS vector), ?)
                """;
        try (var statement = connection.prepareStatement(sql)) {
            statement.setLong(1, faceId);
            statement.setLong(2, contractId);
            statement.setString(3, vectorLiteral(embedding));
            statement.setFloat(4, norm(embedding));
            statement.executeUpdate();
        }
    }

    private FaceSearchCandidate map(ResultSet result) throws SQLException {
        return new FaceSearchCandidate(
                result.getLong(1), result.getString(2), result.getString(3),
                toFloatArray(result.getArray(4)), result.getDouble(5));
    }

    private float[] toFloatArray(Array array) throws SQLException {
        var values = (Float[]) array.getArray();
        var result = new float[values.length];
        for (int index = 0; index < values.length; index++) {
            result[index] = values[index];
        }
        return result;
    }

    private String vectorLiteral(float[] values) {
        var builder = new StringBuilder(values.length * 12).append('[');
        for (int index = 0; index < values.length; index++) {
            if (index > 0) {
                builder.append(',');
            }
            builder.append(Float.toString(values[index]));
        }
        return builder.append(']').toString();
    }

    private float norm(float[] values) {
        double sum = 0;
        for (float value : values) {
            sum += (double) value * value;
        }
        return (float) Math.sqrt(sum);
    }
}