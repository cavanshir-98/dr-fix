package tech.masterfix.config;

import org.springframework.security.core.userdetails.User;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.stereotype.Service;
import tech.masterfix.model.Technician;
import tech.masterfix.repository.TechnicianRepository;

@Service("technicianUserDetailsService")
public class TechnicianUserDetailsService implements UserDetailsService {

    private final TechnicianRepository technicianRepository;

    public TechnicianUserDetailsService(TechnicianRepository technicianRepository) {
        this.technicianRepository = technicianRepository;
    }

    @Override
    public UserDetails loadUserByUsername(String username) throws UsernameNotFoundException {
        Technician tech = technicianRepository.findByEmailIgnoreCase(username.trim())
                .orElseThrow(() -> new UsernameNotFoundException("Technician not found"));

        return User.withUsername(tech.getEmail())
                .password(tech.getPasswordHash())
                .accountLocked(tech.isPending())          // -> "application under review"
                .disabled(!tech.isActive() || tech.isRejected())
                .roles("TECHNICIAN")
                .build();
    }
}
