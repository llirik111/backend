package app.domain.service;

import app.domain.exception.ConflictException;
import app.domain.exception.NotFoundException;
import app.domain.exception.UnauthorizedException;
import app.domain.exception.ValidationException;
import app.domain.model.Actor;
import app.domain.model.AppUser;
import app.domain.model.Client;
import app.domain.model.ClientStatus;
import app.domain.model.Membership;
import app.domain.model.UnlimitedMembership;
import app.domain.model.VisitBasedMembership;
import app.domain.repository.ClientRepository;
import app.domain.repository.MembershipRepository;
import app.domain.repository.UserRepository;
import app.domain.repository.VisitRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

@Service
public class ClientService {
    private final ClientRepository clientRepository;
    private final MembershipRepository membershipRepository;
    private final VisitRepository visitRepository;
    private final UserRepository userRepository;
    private final CurrentActorProvider actorProvider;

    public ClientService(
            ClientRepository clientRepository,
            MembershipRepository membershipRepository,
            VisitRepository visitRepository,
            UserRepository userRepository,
            CurrentActorProvider actorProvider
    ) {
        this.clientRepository = clientRepository;
        this.membershipRepository = membershipRepository;
        this.visitRepository = visitRepository;
        this.userRepository = userRepository;
        this.actorProvider = actorProvider;
    }

    Actor resolveActiveActor() {
        Actor actor = actorProvider.currentActor();
        actor.requireAuthenticated();
        if (actor.userId() == null) {
            return actor;
        }
        AppUser user = userRepository.findById(actor.userId())
                .orElseThrow(() -> new UnauthorizedException("Authenticated user not found"));
        if (!user.isEnabled()) {
            throw new UnauthorizedException("User account is locked");
        }
        return new Actor(user.getId(), user.getRole());
    }

    @Transactional
    public Client createClient(String fullName, String phone, String email, LocalDate birthDate) {
        return createClient(fullName, phone, email, birthDate, null);
    }

    @Transactional
    public Client createClient(String fullName, String phone, String email, LocalDate birthDate, String preferredLocker) {
        Actor actor = actorProvider.currentActor();
        actor.requireAuthenticated();
        AppUser owner = null;
        if (actor.userId() != null) {
            owner = userRepository.findById(actor.userId())
                    .orElseThrow(() -> new UnauthorizedException("Authenticated user not found"));
            if (!owner.isEnabled()) {
                throw new UnauthorizedException("User account is locked");
            }
        }
        Client client = Client.create(fullName, phone, email, birthDate, preferredLocker);
        if (clientRepository.findByPhone(client.getPhone()).isPresent()) {
            throw new ConflictException("Client with phone " + client.getPhone() + " already exists");
        }
        if (clientRepository.findByEmailIgnoreCase(client.getEmail()).isPresent()) {
            throw new ConflictException("Client with email " + client.getEmail() + " already exists");
        }
        if (owner != null) {
            client.setOwner(owner);
        }
        return clientRepository.saveAndFlush(client);
    }

    @Transactional(readOnly = true)
    public Client getClient(Long id) {
        Actor actor = resolveActiveActor();
        if (id == null) throw new ValidationException("Client id must not be null");
        Client client = clientRepository.findById(id)
                .orElseThrow(() -> new NotFoundException("Client not found with id: " + id));
        actor.requireOwnerOrAdmin(client.getOwnerId());
        return client;
    }

    @Transactional
    public Client getClientForUpdate(Long id) {
        Actor actor = resolveActiveActor();
        Client client = getClientForUpdateUnchecked(id);
        actor.requireOwnerOrAdmin(client.getOwnerId());
        return client;
    }

    Client getClientForUpdateUnchecked(Long id) {
        if (id == null) throw new ValidationException("Client id must not be null");
        return clientRepository.findByIdForUpdate(id)
                .orElseThrow(() -> new NotFoundException("Client not found with id: " + id));
    }

    @Transactional
    public Client updateClient(Long id, String fullName, String phone, String email, LocalDate birthDate) {
        Client client = getClientForUpdate(id);
        return applyClientUpdate(client, fullName, phone, email, birthDate, client.getPreferredLocker());
    }

    @Transactional
    public Client updateClient(Long id, String fullName, String phone, String email, LocalDate birthDate, String preferredLocker) {
        Client client = getClientForUpdate(id);
        return applyClientUpdate(client, fullName, phone, email, birthDate, preferredLocker);
    }

    private Client applyClientUpdate(Client client, String fullName, String phone, String email, LocalDate birthDate, String preferredLocker) {
        String validPhone = Client.validatePhone(phone);
        String validEmail = Client.validateEmail(email);
        clientRepository.findByPhone(validPhone).ifPresent(e -> {
            if (!e.getId().equals(client.getId())) throw new ConflictException("Phone " + validPhone + " is already in use");
        });
        clientRepository.findByEmailIgnoreCase(validEmail).ifPresent(e -> {
            if (!e.getId().equals(client.getId())) throw new ConflictException("Email " + validEmail + " is already in use");
        });
        client.update(fullName, validPhone, validEmail, birthDate, preferredLocker);
        return clientRepository.saveAndFlush(client);
    }

    @Transactional
    public void deleteClient(Long id) {
        if (id == null) throw new ValidationException("Client id must not be null");
        Client client = getClientForUpdate(id);
        Long clientId = client.getId();
        if (visitRepository.existsActiveByClientId(clientId)) {
            throw new ConflictException("Cannot delete client while they are inside the gym");
        }
        if (membershipRepository.existsActiveOrFrozenByClientId(clientId)) {
            throw new ConflictException("Cannot delete client with active or frozen memberships");
        }
        if (membershipRepository.existsByClientId(clientId) || visitRepository.existsByClientId(clientId)) {
            throw new ConflictException("Cannot delete client with existing memberships or visit history; block client instead");
        }
        clientRepository.deleteById(clientId);
    }

    @Transactional(readOnly = true)
    public List<Client> listClients(String query, ClientStatus status) {
        Actor actor = resolveActiveActor();
        Long ownerFilter = actor.isAdmin() ? null : actor.userId();
        return clientRepository.findByFilter(ownerFilter, query, status);
    }

    @Transactional(readOnly = true)
    public List<Client> listClientsWithMemberships() {
        Actor actor = actorProvider.currentActor();
        actor.requireAuthenticated();
        if (actor.isAdmin()) {
            return clientRepository.findAllWithMemberships();
        }
        return clientRepository.findAllWithMembershipsByOwnerId(actor.userId());
    }

    @Transactional
    public Client blockClient(Long id) {
        resolveActiveActor().requireAdmin();
        Client client = getClientForUpdateUnchecked(id);
        client.block();
        return clientRepository.saveAndFlush(client);
    }

    @Transactional
    public Client unblockClient(Long id) {
        resolveActiveActor().requireAdmin();
        Client client = getClientForUpdateUnchecked(id);
        client.unblock();
        return clientRepository.saveAndFlush(client);
    }

    @Transactional
    public Client assignOwner(Long clientId, Long targetUserId) {
        resolveActiveActor().requireAdmin();
        if (clientId == null || targetUserId == null) {
            throw new ValidationException("Client id and user id must not be null");
        }
        AppUser targetUser = userRepository.findById(targetUserId)
                .orElseThrow(() -> new NotFoundException("User not found with id: " + targetUserId));
        Client client = getClientForUpdateUnchecked(clientId);
        client.setOwner(targetUser);
        return clientRepository.saveAndFlush(client);
    }

    @Transactional
    public int seed(int clientsCount, int membershipsPerClient) {
        resolveActiveActor().requireAdmin();
        if (clientsCount <= 0 || clientsCount > 10000) {
            throw new ValidationException("Clients count must be between 1 and 10000");
        }
        if (membershipsPerClient < 0 || membershipsPerClient > 50) {
            throw new ValidationException("Memberships per client must be between 0 and 50");
        }
        String batchToken = UUID.randomUUID().toString().replace("-", "").substring(0, 8);
        int totalCreated = 0;
        for (int i = 1; i <= clientsCount; i++) {
            String phone = "+7-999-" + batchToken + "-" + i;
            String email = "client_" + batchToken + "_" + i + "@example.com";
            Client client = Client.create("Client " + i, phone, email, LocalDate.of(1990, 1, 1), "L-" + (101 + ((i - 1) % 100)));
            client = clientRepository.save(client);
            for (int j = 1; j <= membershipsPerClient; j++) {
                Membership m = (j % 2 == 1)
                        ? UnlimitedMembership.create(client, LocalDate.now().minusDays(5), 30, BigDecimal.valueOf(2500))
                        : VisitBasedMembership.create(client, LocalDate.now().minusDays(2), 30, 10, BigDecimal.valueOf(3000));
                membershipRepository.save(m);
            }
            totalCreated++;
        }
        return totalCreated;
    }
}
