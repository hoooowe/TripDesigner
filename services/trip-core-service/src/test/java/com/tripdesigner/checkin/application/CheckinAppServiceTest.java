package com.tripdesigner.checkin.application;

import com.tripdesigner.checkin.domain.TripCheckinRepository;
import com.tripdesigner.common.exception.BizException;
import com.tripdesigner.common.response.ResultCode;
import com.tripdesigner.common.security.UserContext;
import com.tripdesigner.common.security.UserContextHolder;
import com.tripdesigner.trip.domain.*;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class CheckinAppServiceTest {

    private TripCheckinRepository checkinRepository;
    private TripRepository tripRepository;
    private CheckinAppService service;

    @BeforeEach
    void setUp() {
        checkinRepository = mock(TripCheckinRepository.class);
        tripRepository = mock(TripRepository.class);
        service = new CheckinAppService(checkinRepository, tripRepository,
                mock(TripDayRepository.class), mock(TripActivityRepository.class));
        UserContextHolder.set(new UserContext(7L, "user@example.com"));
    }

    @AfterEach
    void tearDown() {
        UserContextHolder.clear();
    }

    @Test
    void listByTrip_rejectsAnotherUsersTrip() {
        when(tripRepository.findById(42L)).thenReturn(Optional.of(
                Trip.builder().id(42L).userId(8L).build()));

        BizException exception = assertThrows(BizException.class, () -> service.listByTrip(42L));

        assertEquals(ResultCode.TRIP_NOT_OWNER, exception.getResultCode());
        verifyNoInteractions(checkinRepository);
    }
}
