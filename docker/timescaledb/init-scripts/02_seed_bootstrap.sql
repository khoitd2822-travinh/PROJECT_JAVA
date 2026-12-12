-- Bootstrap data the dashboard needs to render any device at all.
--
-- The backend only serves farmId=1 / zoneId=1 (see FarmService and
-- TelemetryController), so those rows must exist for a fresh install to show
-- anything. Every statement is idempotent: re-running this file is safe.
--
-- Ordering note: on a brand-new volume this file runs before Spring Boot /
-- Hibernate creates the JPA tables, so the whole block is skipped when the
-- tables are absent. start_system.py re-applies this same file after the backend
-- is up, which is also what fixes teammates whose volume already existed.

DO $$
BEGIN
    IF to_regclass('public.role') IS NULL
       OR to_regclass('public.zones') IS NULL
       OR to_regclass('public.devices') IS NULL THEN
        RAISE NOTICE 'JPA tables not created yet; skipping bootstrap seed.';
        RETURN;
    END IF;

    INSERT INTO role (id, name)
    VALUES (1, 'ROLE_OWNER')
    ON CONFLICT (id) DO NOTHING;

    -- Without a zone row the dashboard has nothing to scope its queries to.
    INSERT INTO zones (id, zone_name, description, farm_id, created_at)
    VALUES (1, 'Khu A', 'Khu nuoi mac dinh', 1, NOW())
    ON CONFLICT (id) DO NOTHING;

    -- Actuators referenced by the device control panel.
    INSERT INTO devices (id, name, device_type, status, control_mode, zone_id, farm_id)
    VALUES
        (1, 'Quat thong gio', 'FAN',        'OFF', 'AUTO', 1, 1),
        (2, 'Quat loc khoi',  'FAN',        'OFF', 'AUTO', 1, 1),
        (3, 'May phun suong', 'HUMIDIFIER', 'OFF', 'AUTO', 1, 1),
        (4, 'May suoi',       'HEATER',     'OFF', 'AUTO', 1, 1),
        (5, 'Bao dong',       'ALARM',      'OFF', 'AUTO', 1, 1)
    ON CONFLICT (id) DO NOTHING;
END $$;
