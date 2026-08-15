ALTER TABLE train_ticket_info
    ADD COLUMN service_date DATE,
    ADD COLUMN duration_minutes INTEGER,
    ADD COLUMN train_type VARCHAR(32);

CREATE INDEX idx_train_ticket_route_date_price
    ON train_ticket_info(departure_station, arrival_station, service_date, ticket_class, price);

COMMENT ON COLUMN train_ticket_info.service_date IS
    '实际开行日期；NULL 表示可按每日时刻模板参与路线价格查询';
