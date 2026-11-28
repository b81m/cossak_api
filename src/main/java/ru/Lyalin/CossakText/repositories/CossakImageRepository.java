package ru.Lyalin.CossakText.repositories;

import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Slice;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;
import ru.Lyalin.CossakText.entities.CossakImage;

import java.time.Instant;
import java.util.Optional;

@Repository
public interface CossakImageRepository extends JpaRepository<CossakImage,Long> {
    Slice<CossakImage> findByUser_IdOrderByIdDesc(Long userId, Pageable pageable);

    @Query("""
            SELECT c FROM CossakImage c
            WHERE c.user.id = :userId
              AND LOWER(COALESCE(c.correctedText, c.text)) LIKE LOWER(:pattern) ESCAPE '!'
            ORDER BY c.id DESC
            """)
    Slice<CossakImage> searchTranscripts(@Param("userId") Long userId, @Param("pattern") String pattern, Pageable pageable);

    @Query(value = """
            SELECT * FROM cossak_images
            WHERE recognition_status IN ('PENDING', 'PROCESSING')
              AND (recognition_status = 'PENDING' OR recognition_started_at <= :staleBefore)
            ORDER BY id
            LIMIT 1 FOR UPDATE SKIP LOCKED
            """, nativeQuery = true)
    Optional<CossakImage> lockNextRecognition(@Param("staleBefore") Instant staleBefore);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT c FROM CossakImage c WHERE c.id = :id")
    Optional<CossakImage> lockById(@Param("id") Long id);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT c FROM CossakImage c WHERE c.id = :id AND c.user.id = :userId")
    Optional<CossakImage> lockOwnedById(@Param("id") Long id, @Param("userId") Long userId);

    @Query("SELECT c FROM CossakImage c WHERE c.id = :imageId and c.user.id = :userId")
    Optional<CossakImage> findCossakByIdAndUserId(@Param("imageId") Long imageId,@Param("userId")  Long userId);

    @Modifying
    @Query("""
            UPDATE CossakImage c
            SET c.recognitionStatus = ru.Lyalin.CossakText.enums.RecognitionStatus.PENDING,
                c.recognitionError = null
            WHERE c.user.id = :userId
              AND c.recognitionStatus = ru.Lyalin.CossakText.enums.RecognitionStatus.FAILED
            """)
    int retryAllFailedForUser(@Param("userId") Long userId);

    @EntityGraph(attributePaths = "user")
    Slice<CossakImage> findByUser_Institution_IdOrderByIdDesc(Long institutionId, Pageable pageable);

    @EntityGraph(attributePaths = "user")
    @Query("""
            SELECT c FROM CossakImage c
            WHERE c.user.institution.id = :institutionId
              AND LOWER(COALESCE(c.correctedText, c.text)) LIKE LOWER(:pattern) ESCAPE '!'
            ORDER BY c.id DESC
            """)
    Slice<CossakImage> searchInstitutionTranscripts(@Param("institutionId") Long institutionId,
                                                    @Param("pattern") String pattern,
                                                    Pageable pageable);
}
