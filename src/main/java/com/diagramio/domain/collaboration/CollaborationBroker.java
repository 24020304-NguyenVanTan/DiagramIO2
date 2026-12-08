package com.diagramio.domain.collaboration;

import java.util.UUID;
import java.util.function.Consumer;

/**
 * Kênh đồng bộ thời gian thực giữa các bản app.
 * Khi chạy 1 bản app dùng bản cài đặt in-memory; khi chạy nhiều bản app dùng Redis Pub/Sub.
 */
public interface CollaborationBroker {

    /** Mã định danh duy nhất của bản app hiện tại (dùng để chống lặp tin từ kênh chung). */
    String instanceId();

    /** Đăng ký hàm xử lý thông điệp nhận từ các bản app khác. */
    void setMessageListener(Consumer<CollaborationMessage> listener);

    /** Bắt đầu nghe kênh của sơ đồ khi có phiên WebSocket đầu tiên trên bản app này mở sơ đồ đó. */
    void subscribe(UUID diagramId);

    /** Ngừng nghe kênh của sơ đồ khi phiên WebSocket cuối cùng trên bản app này rời đi. */
    void unsubscribe(UUID diagramId);

    /** Phát thông điệp lên kênh chung để các bản app khác chuyển tiếp xuống WebSocket của chúng. */
    void publish(CollaborationMessage message);
}

