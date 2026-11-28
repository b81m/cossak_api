ALTER TABLE cossak_images
    ADD COLUMN recognition_status varchar(10) NOT NULL DEFAULT 'DONE',
    ADD COLUMN recognition_claim uuid,
    ADD COLUMN recognition_started_at timestamptz,
    ADD CONSTRAINT ck_cossak_images_recognition_status
        CHECK (recognition_status IN ('PENDING', 'PROCESSING', 'DONE', 'FAILED')),
    ADD CONSTRAINT ck_cossak_images_recognition_claim
        CHECK (
            (recognition_status = 'PROCESSING' AND recognition_claim IS NOT NULL AND recognition_started_at IS NOT NULL)
            OR
            (recognition_status <> 'PROCESSING' AND recognition_claim IS NULL AND recognition_started_at IS NULL)
        );

CREATE INDEX ix_cossak_images_recognition_queue ON cossak_images (id)
    WHERE recognition_status IN ('PENDING', 'PROCESSING');
