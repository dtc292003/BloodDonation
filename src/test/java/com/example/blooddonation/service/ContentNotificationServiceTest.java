package com.example.blooddonation.service;
import com.example.blooddonation.dto.ContentDtos.WriteContent;
import com.example.blooddonation.entity.*;
import com.example.blooddonation.enums.*;
import com.example.blooddonation.repository.*;
import com.example.blooddonation.service.impl.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.*;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.web.server.ResponseStatusException;
import java.time.LocalDateTime;
import java.util.Optional;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class ContentNotificationServiceTest {
    @Mock ContentRepository contentRepo;
    @Mock NotificationRepository notificationRepo;
    @Mock ServiceAccessSupport access;
    @Mock PermissionService permissions;
    @Mock NotificationWriter writer;
    @InjectMocks ContentServiceImpl contents;
    @InjectMocks NotificationServiceImpl inbox;
    private User user(int id,RoleName name) {
        User u=new User(); u.setUserId(id); Role r=new Role(); r.setRoleName(name); u.setRole(r); return u;
    }
    private Content article(User author,ContentStatus status) {
        Content c=new Content(); c.setContentId(20); c.setCreatedByUser(author); c.setContentStatus(status);
        c.setTitle("Synthetic"); c.setBody("Body"); c.setContentType(ContentType.NEWS); return c;
    }
    @Test void userCannotCreateContent() {
        when(access.account(1)).thenReturn(user(1,RoleName.USER));
        assertEquals(403,assertThrows(ResponseStatusException.class,()->contents.create(1,new WriteContent("T","B",ContentType.NEWS))).getStatusCode().value());
        verifyNoInteractions(contentRepo);
    }
    @Test void medicalPublishesOwnDraftWithoutModerator() {
        User u=user(44,RoleName.MEDICAL); Content c=article(u,ContentStatus.DRAFT);
        when(access.account(44)).thenReturn(u); when(contentRepo.findByIdForUpdate(20)).thenReturn(Optional.of(c));
        when(contentRepo.saveAndFlush(c)).thenReturn(c);
        var result=contents.publish(44,20);
        assertEquals(ContentStatus.PUBLISHED,result.contentStatus()); assertNull(result.moderatorId()); assertNotNull(result.publishedAt());
        verifyNoInteractions(permissions,writer);
    }
    @Test void medicalCannotEditAnotherAuthorsArticle() {
        when(access.account(44)).thenReturn(user(44,RoleName.MEDICAL));
        when(contentRepo.findByIdForUpdate(20)).thenReturn(Optional.of(article(user(45,RoleName.MEDICAL),ContentStatus.DRAFT)));
        assertEquals(403,assertThrows(ResponseStatusException.class,()->contents.update(44,20,new WriteContent("T","B",ContentType.NEWS))).getStatusCode().value());
        verify(contentRepo,never()).saveAndFlush(any());
    }
    @Test void hiddenArticleCannotBeRepublished() {
        User u=user(44,RoleName.MEDICAL); when(access.account(44)).thenReturn(u);
        when(contentRepo.findByIdForUpdate(20)).thenReturn(Optional.of(article(u,ContentStatus.HIDDEN)));
        assertEquals(409,assertThrows(ResponseStatusException.class,()->contents.publish(44,20)).getStatusCode().value());
    }
    @Test void adminRequiresPermission() {
        when(access.account(13)).thenReturn(user(13,RoleName.ADMIN));
        when(permissions.hasPermission(13,PermissionCode.ADMIN_MANAGE_CONTENT)).thenReturn(false);
        assertEquals(403,assertThrows(ResponseStatusException.class,()->contents.hide(13,20)).getStatusCode().value());
        verifyNoInteractions(contentRepo);
    }
    @Test void adminHideRecordsEmployeeAndNotifiesCreator() {
        User admin=user(13,RoleName.ADMIN); Employee e=new Employee();e.setEmployeeId(9);admin.setEmployee(e);
        Content c=article(user(44,RoleName.MEDICAL),ContentStatus.PUBLISHED);
        when(access.account(13)).thenReturn(admin);when(permissions.hasPermission(13,PermissionCode.ADMIN_MANAGE_CONTENT)).thenReturn(true);
        when(contentRepo.findByIdForUpdate(20)).thenReturn(Optional.of(c));when(contentRepo.saveAndFlush(c)).thenReturn(c);
        var v=contents.hide(13,20);assertEquals(ContentStatus.HIDDEN,v.contentStatus());assertEquals(9,v.moderatorId());assertEquals(44,v.creatorId());verify(writer).contentHidden(c);
    }
    @Test void cannotReadAnotherUsersNotification() {
        when(notificationRepo.lockOwned(12,2)).thenReturn(Optional.empty());
        assertEquals(404,assertThrows(ResponseStatusException.class,()->inbox.read(2,12)).getStatusCode().value());
        verify(notificationRepo,never()).saveAndFlush(any());
    }
    @Test void alreadyReadKeepsOriginalTimestamp() {
        Notification n=new Notification();n.setNotificationId(12);n.setIsRead(true);LocalDateTime at=LocalDateTime.of(2026,12,9,10,0);n.setReadAt(at);
        when(notificationRepo.lockOwned(12,2)).thenReturn(Optional.of(n));
        assertEquals(at,inbox.read(2,12).readAt());verify(notificationRepo,never()).saveAndFlush(any());
    }
    @Test void testPublicationNotifiesOnlyDonorWithoutResultData() {
        User u=user(34,RoleName.USER);Citizen citizen=new Citizen();citizen.setUser(u);DonorProfile donor=new DonorProfile();donor.setCitizen(citizen);
        EventRegistration r=new EventRegistration();r.setDonorProfile(donor);HealthScreening h=new HealthScreening();h.setRegistration(r);
        DonationRecord d=new DonationRecord();d.setScreening(h);BloodTest t=new BloodTest();t.setTestId(9);t.setDonation(d);t.setHiv(BloodTestResult.POSITIVE);
        new NotificationWriter(notificationRepo).bloodTestPublished(t);
        ArgumentCaptor<Notification> cap=ArgumentCaptor.forClass(Notification.class);verify(notificationRepo).save(cap.capture());
        Notification n=cap.getValue();assertEquals(34,n.getUser().getUserId());assertEquals("BLOOD_TEST",n.getReferenceType());assertEquals(9,n.getReferenceId());
        assertFalse(n.getContent().contains("POSITIVE"));assertFalse(n.getContent().contains("HIV"));assertFalse(n.getIsRead());
    }
}