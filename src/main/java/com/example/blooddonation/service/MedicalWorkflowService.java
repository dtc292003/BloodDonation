package com.example.blooddonation.service;

import com.example.blooddonation.dto.MedicalWorkflowDtos.BloodTestRequest;
import com.example.blooddonation.dto.MedicalWorkflowDtos.BloodTestView;
import com.example.blooddonation.dto.MedicalWorkflowDtos.DonationQueueItem;
import com.example.blooddonation.dto.MedicalWorkflowDtos.DonationView;
import com.example.blooddonation.dto.MedicalWorkflowDtos.FinishDonationRequest;
import com.example.blooddonation.dto.MedicalWorkflowDtos.RegistrationQueueItem;
import com.example.blooddonation.dto.MedicalWorkflowDtos.ScreeningRequest;
import com.example.blooddonation.dto.MedicalWorkflowDtos.ScreeningView;
import com.example.blooddonation.dto.MedicalWorkflowDtos.StartDonationRequest;
import com.example.blooddonation.dto.MedicalWorkflowDtos.TestQueueItem;

import java.util.List;

public interface MedicalWorkflowService {

    List<RegistrationQueueItem> screeningQueue(Integer actorId);

    ScreeningView screen(Integer actorId, ScreeningRequest request);

    List<DonationQueueItem> donationQueue(Integer actorId);

    DonationView start(Integer actorId, StartDonationRequest request);

    DonationView finish(Integer actorId, Integer donationId, FinishDonationRequest request);

    List<TestQueueItem> testQueue(Integer actorId);

    BloodTestView recordTest(Integer actorId, Integer donationId, BloodTestRequest request);

    BloodTestView updateTest(Integer actorId, Integer testId, BloodTestRequest request);

    BloodTestView publishTest(Integer actorId, Integer testId);

    List<DonationView> myDonations(Integer actorId);

    List<BloodTestView> myBloodTests(Integer actorId);
}