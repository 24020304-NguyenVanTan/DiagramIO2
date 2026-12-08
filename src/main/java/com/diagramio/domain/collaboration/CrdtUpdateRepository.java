package com.diagramio.domain.collaboration;

import java.util.List;
import java.util.UUID;

/** Cổng lưu trữ các gói tin CRDT nhị phân của sơ đồ; tầng infrastructure cài đặt bằng JPA. */
public interface CrdtUpdateRepository {

    CrdtUpdate save(CrdtUpdate update);

    List<CrdtUpdate> findByDiagramIdOrderByIdAsc(UUID diagramId);

    void deleteByDiagramId(UUID diagramId);
}

