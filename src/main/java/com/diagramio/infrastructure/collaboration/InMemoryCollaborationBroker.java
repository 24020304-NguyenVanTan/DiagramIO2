package com.diagramio.infrastructure.collaboration;

import com.diagramio.domain.collaboration.CollaborationBroker;
import com.diagramio.domain.collaboration.CollaborationMessage;
import java.util.UUID;
import java.util.function.Consumer;

/**
 * Broker mặc định khi chạy 1 bản app: không cần Redis, mọi phiên WebSocket đều nằm trên cùng tiến trình
 * và được chuyển tiếp trực tiếp trong bộ nhớ.
 */
public class InMemoryCollaborationBroker implements CollaborationBroker {

    private final String instanceId;

    public InMemoryCollaborationBroker() {
        this(UUID.randomUUID().toString());
    }

    public InMemoryCollaborationBroker(String instanceId) {
        this.instanceId = instanceId;
    }

    @Override
    public String instanceId() {
        return instanceId;
    }

    @Override
    public void setMessageListener(Consumer<CollaborationMessage> listener) {
        // Không có bản app từ xa trong chế độ 1 bản app.
    }

    @Override
    public void subscribe(UUID diagramId) {
        // Không cần đăng ký kênh ngoài.
    }

    @Override
    public void unsubscribe(UUID diagramId) {
        // Không cần hủy kênh ngoài.
    }

    @Override
    public void publish(CollaborationMessage message) {
        // Không cần phát ra ngoài khi chỉ chạy 1 bản app.
    }
}

