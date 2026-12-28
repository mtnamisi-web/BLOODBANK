package com.bloodbank.service;
import com.bloodbank.model.Facility;
import com.bloodbank.repository.FacilityRepo;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Component;
@Component
public class DataInitializer implements ApplicationRunner {
  final FacilityRepo facilities;
  DataInitializer(FacilityRepo f){ facilities=f; }
  @Override public void run(ApplicationArguments args){
    if (facilities.count()>0) return;
    seed("Kabarak University Hospital","Hospital","Kabarak","Nakuru","Kabarak University, Nakuru, Kenya","+254 51 221 0000",3);
    seed("KNBTS Nakuru Regional Blood Transfusion Centre","Blood Centre","Nakuru","Nakuru","Nakuru, Kenya","+254 51 221 1000",5);
    seed("Kabarak University Campus Blood Drive","Campus Drive","Kabarak","Nakuru","Kabarak University Campus","+254 700 000 000",3);
    seed("Nakuru County Health Blood Hub","County Hub","Nakuru","Nakuru","Nakuru County, Kenya","+254 51 221 2000",5);
    System.out.println("[BLOODY ONLINE] Seeded default facilities (Kabarak University Hospital ready).");
  }
  void seed(String name,String type,String city,String county,String address,String phone,int threshold){
    if (facilities.findByNameIgnoreCase(name).isPresent()) return;
    Facility f=new Facility();
    f.setName(name); f.setType(type); f.setCity(city); f.setCounty(county);
    f.setAddress(address); f.setPhone(phone); f.setLowStockThreshold(threshold);
    facilities.save(f);
  }
}
