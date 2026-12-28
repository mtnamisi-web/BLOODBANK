package com.bloodbank.controller;

import com.bloodbank.model.AppUser;
import com.bloodbank.model.Appointment;
import com.bloodbank.repository.ApptRepo;
import com.bloodbank.repository.UserRepo;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class AppointmentControllerTest {
  @Mock ApptRepo appts;
  @Mock UserRepo users;
  @InjectMocks AppointmentController controller;

  @Test
  @SuppressWarnings("null")
  void doesNotCompleteFutureAppointment() {
    Appointment appointment = new Appointment();
    appointment.setAppointmentId(1L);
    appointment.setDonorId(7L);
    appointment.setAppointmentDate(LocalDateTime.now().plusDays(1));
    appointment.setStatus("Scheduled");
    when(appts.findById(1L)).thenReturn(Optional.of(appointment));

    ResponseEntity<?> response = controller.complete(1L);

    assertEquals(HttpStatus.UNPROCESSABLE_CONTENT, response.getStatusCode());
    assertEquals("Scheduled", appointment.getStatus());
    verify(appts, never()).save(any(Appointment.class));
    verify(users, never()).save(any(AppUser.class));
  }

  @Test
  @SuppressWarnings("null")
  void completingPastScheduledAppointmentStartsDonorCooldown() {
    Appointment appointment = new Appointment();
    appointment.setAppointmentId(1L);
    appointment.setDonorId(7L);
    appointment.setAppointmentDate(LocalDateTime.now().minusDays(1));
    appointment.setStatus("Scheduled");
    AppUser donor = new AppUser();
    donor.setUserId(7L);
    when(appts.findById(1L)).thenReturn(Optional.of(appointment));
    when(users.findById(7L)).thenReturn(Optional.of(donor));

    ResponseEntity<?> response = controller.complete(1L);

    assertEquals(HttpStatus.OK, response.getStatusCode());
    assertEquals("Completed", appointment.getStatus());
    assertEquals(LocalDate.now(), donor.getLastDonationDate());
    verify(appts).save(appointment);
    verify(users).save(donor);
  }
}
