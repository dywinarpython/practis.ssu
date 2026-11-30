package org.ssu.service.impl;

import org.ssu.dto.request.MovementCreateRequest;
import org.ssu.dto.response.MovementResponse;
import org.ssu.entity.MaterialValue;
import org.ssu.enums.MovementStatus;
import org.ssu.enums.MovementType;
import org.ssu.exception.ResourceNotFoundException;
import org.ssu.mapper.MovementMapper;
import org.ssu.projection.MovementProjection;
import org.ssu.repository.MaterialValueRepository;
import org.ssu.repository.MovementRepository;
import org.ssu.repository.WarehouseRepository;
import org.ssu.service.MovementService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

@Service
@RequiredArgsConstructor
public class MovementServiceImpl implements MovementService {

    private final MovementRepository movementRepository;
    private final WarehouseRepository warehouseRepository;
    private final MaterialValueRepository materialValueRepository;
    private final MovementMapper movementMapper;

    @Override
    @Transactional(readOnly = true)
    public List<MovementResponse> getAll() {
        return movementRepository.findAllMovements().stream()
                .map(movementMapper::toResponse)
                .toList();
    }

    @Override
    @Transactional(readOnly = true)
    public MovementResponse getById(Integer id) {
        MovementProjection projection = movementRepository.findMovementById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Движение с ID " + id + " не найдено."));
        return movementMapper.toResponse(projection);
    }

    @Override
    @Transactional
    public MovementResponse create(MovementCreateRequest request) {
        Integer destination = request.getWarehouseId();
        validateWarehouseExists(destination);
        MaterialValue value = materialValueRepository.lockActiveMaterialValue(request.getMaterialValueId())
                .orElseThrow(() -> new ResourceNotFoundException(
                        "Материальная ценность с ID " + request.getMaterialValueId() + " не найдена."));

        Integer source = value.getWarehouseId();
        if (source == null) {
            source = movementRepository.findLastArrivalWarehouse(value.getId()).orElse(null);
        }

        boolean warehouseChanged = source != null && !source.equals(destination);
        Integer id;
        if (warehouseChanged) {
            Integer departureId = insertMovement(request, source, MovementType.OUTGOING);
            Integer arrivalId = insertMovement(request, destination, MovementType.INCOMING);
            id = request.getMovementType() == MovementType.OUTGOING ? departureId : arrivalId;
        } else {
            id = insertMovement(request, destination, request.getMovementType());
        }

        boolean firstArrival = value.getWarehouseId() == null && request.getMovementType() == MovementType.INCOMING;
        if (request.getStatus() == MovementStatus.COMPLETED && (warehouseChanged || firstArrival)) {
            materialValueRepository.setWarehouse(value.getId(), destination);
        }
        return getById(id);
    }

    private void validateWarehouseExists(Integer warehouseId) {
        if (!warehouseRepository.existsWarehouse(warehouseId)) {
            throw new ResourceNotFoundException("Склад с ID " + warehouseId + " не найден.");
        }
    }

    private Integer insertMovement(MovementCreateRequest request, Integer warehouseId, MovementType type) {
        return movementRepository.insertMovement(warehouseId, type.name(), request.getStatus().name(),
                request.getDate(), request.getMaterialValueId());
    }
}
