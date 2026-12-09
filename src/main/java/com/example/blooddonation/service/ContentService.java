package com.example.blooddonation.service;
import com.example.blooddonation.dto.ContentDtos.*;
import java.util.List;
public interface ContentService {
    List<FeedItem> feed(Integer actor,int page,int size);
    PublicContent detail(Integer actor,Integer id);
    List<ManagedContent> managed(Integer actor,int page,int size);
    ManagedContent managedDetail(Integer actor,Integer id);
    ManagedContent create(Integer actor,WriteContent in);
    ManagedContent update(Integer actor,Integer id,WriteContent in);
    ManagedContent publish(Integer actor,Integer id);
    ManagedContent hide(Integer actor,Integer id);
}