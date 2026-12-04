package ch.usi.partyboxbe.service;

import ch.usi.partyboxbe.dto.api.ActivityDto;
import ch.usi.partyboxbe.dto.api.MeasurementLogDto;
import ch.usi.partyboxbe.dto.api.RegistrationDto;
import ch.usi.partyboxbe.repository.MeasurementRepository;
import ch.usi.partyboxbe.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Limit;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Storico per i log della dashboard: ultime registrazioni e ultime misure. */
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class ActivityService {

    private final UserRepository userRepository;
    private final MeasurementRepository measurementRepository;

    public ActivityDto recent(int limit) {
        return new ActivityDto(
                userRepository.findByOrderByCreatedAtDescIdDesc(Limit.of(limit)).stream()
                        .map(RegistrationDto::from).toList(),
                measurementRepository.findByOrderByMeasuredAtDescIdDesc(Limit.of(limit)).stream()
                        .map(MeasurementLogDto::from).toList());
    }
}
