package org.ssu.service.impl;

import org.ssu.dto.request.ValueTransferCreateRequest;
import org.ssu.dto.response.ValueTransferResponse;
import org.ssu.entity.MaterialValue;
import org.ssu.exception.BadRequestException;
import org.ssu.exception.ResourceNotFoundException;
import org.ssu.mapper.ValueTransferMapper;
import org.ssu.projection.ValueTransferProjection;
import org.ssu.repository.MaterialValueRepository;
import org.ssu.repository.ResponsiblePersonRepository;
import org.ssu.repository.ValueTransferRepository;
import org.ssu.service.ValueTransferService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;

@Service
@RequiredArgsConstructor
public class ValueTransferServiceImpl implements ValueTransferService {

    private final ValueTransferRepository valueTransferRepository;
    private final ResponsiblePersonRepository responsiblePersonRepository;
    private final MaterialValueRepository materialValueRepository;
    private final ValueTransferMapper valueTransferMapper;

    @Override
    @Transactional(readOnly = true)
    public List<ValueTransferResponse> getAll() {
        return valueTransferRepository.findAllValueTransfers().stream()
                .map(valueTransferMapper::toResponse)
                .toList();
    }

    @Override
    @Transactional(readOnly = true)
    public ValueTransferResponse getById(Integer id) {
        ValueTransferProjection projection = valueTransferRepository.findValueTransferById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Передача с ID " + id + " не найдена."));
        return valueTransferMapper.toResponse(projection);
    }

    @Override
    @Transactional
    public ValueTransferResponse create(ValueTransferCreateRequest request) {
        Integer sender = request.getFromResponsiblePersonId();
        Integer recipient = request.getToResponsiblePersonId();
        if (sender == null || recipient == null) {
            throw new BadRequestException("Укажите отправителя и получателя.");
        }
        if (sender.equals(recipient)) {
            throw new BadRequestException("Отправитель и получатель должны быть разными ответственными лицами.");
        }
        validateResponsiblePersonExists(sender);
        validateResponsiblePersonExists(recipient);

        MaterialValue value = materialValueRepository.lockActiveMaterialValue(request.getMaterialValueId())
                .orElseThrow(() -> new ResourceNotFoundException(
                        "Материальная ценность с ID " + request.getMaterialValueId() + " не найдена."));
        if (!sender.equals(value.getResponsiblePersonId())) {
            throw new ResourceNotFoundException("Ответственное лицо с ID " + sender
                    + " не числится ответственным за материальную ценность с ID " + value.getId() + ".");
        }

        Integer id = valueTransferRepository.insertValueTransfer(sender, recipient, value.getId(),
                request.getDate() == null ? LocalDateTime.now() : request.getDate());
        materialValueRepository.setResponsiblePerson(value.getId(), recipient);
        return getById(id);
    }

    private void validateResponsiblePersonExists(Integer responsiblePersonId) {
        if (!responsiblePersonRepository.existsResponsiblePerson(responsiblePersonId)) {
            throw new ResourceNotFoundException("Ответственное лицо с ID " + responsiblePersonId + " не найдено.");
        }
    }
}
