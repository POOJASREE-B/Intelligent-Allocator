package com.intelligentallocator.service;

import com.intelligentallocator.catalog.SkillIndex;
import com.intelligentallocator.catalog.SkillIndexHolder;
import com.intelligentallocator.domain.AllocationStatus;
import com.intelligentallocator.domain.EmployeeProfile;
import com.intelligentallocator.domain.EmployeeSkill;
import com.intelligentallocator.domain.User;
import com.intelligentallocator.dto.AuthDtos.MessageOut;
import com.intelligentallocator.dto.EmployeeDtos.EmployeeSkillIn;
import com.intelligentallocator.dto.EmployeeDtos.EmployeeSkillOut;
import com.intelligentallocator.dto.EmployeeDtos.MySummaryOut;
import com.intelligentallocator.dto.EmployeeDtos.ProfileOut;
import com.intelligentallocator.dto.PartialBody;
import com.intelligentallocator.exception.ApiException;
import com.intelligentallocator.repository.AllocationRepository;
import com.intelligentallocator.repository.DocumentRepository;
import com.intelligentallocator.repository.EmployeeProfileRepository;
import com.intelligentallocator.repository.EmployeeSkillRepository;
import com.intelligentallocator.repository.UserRepository;
import com.intelligentallocator.security.AuthUser;
import com.intelligentallocator.util.LevelParser;
import com.intelligentallocator.util.LevelParser.ParsedLevel;
import com.intelligentallocator.util.TextNorm;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** What an employee manages about themselves: profile and skills. (Documents: {@link DocumentService}; allocation answers: {@link AllocationService}.) */
@Service
public class EmployeeProfileService {
    private final UserRepository users;
    private final EmployeeProfileRepository profiles;
    private final EmployeeSkillRepository skills;
    private final DocumentRepository documents;
    private final AllocationRepository allocations;
    private final EmployeeDataService data;
    private final SkillIndexHolder indexHolder;
    private final AuditService audit;

    public EmployeeProfileService(UserRepository users, EmployeeProfileRepository profiles, EmployeeSkillRepository skills, DocumentRepository documents,
                                  AllocationRepository allocations, EmployeeDataService data, SkillIndexHolder indexHolder, AuditService audit) {
        this.users = users;
        this.profiles = profiles;
        this.skills = skills;
        this.documents = documents;
        this.allocations = allocations;
        this.data = data;
        this.indexHolder = indexHolder;
        this.audit = audit;
    }

    private User user(AuthUser me) { return users.findById(me.id()).orElseThrow(() -> ApiException.unauthorized("Not authenticated")); }

    private EmployeeProfile profileOf(User user) {
        return profiles.findById(user.getId()).orElseGet(() -> {      // defensive: every employee account is created with one
            EmployeeProfile p = new EmployeeProfile();
            p.setUserId(user.getId());
            return profiles.saveAndFlush(p);
        });
    }

    // ----------------------------------------------------------------------------------------------- profile
    ProfileOut profileOut(User user) {
        EmployeeProfile profile = profileOf(user);
        LocalDate today = LocalDate.now();
        EmployeeData d = data.loadOne(user.getId(), today, today, false);
        double committed = d == null ? 0.0 : d.committedHours();
        List<EmployeeSkill> own = d == null ? skills.findByEmployeeId(user.getId()) : d.skills();
        int unset = (int) own.stream().filter(EmployeeSkill::isLevelAssumed).count();
        return new ProfileOut(user.getId(), user.getEmail(), user.getFullName(), profile.getHeadline(), profile.getBio(), profile.getLocation(), profile.getYearsExperience(),
            profile.getInterests() == null ? List.of() : profile.getInterests(), profile.isOpenToWork(), EmployeeDataService.availabilityOf(profile, committed), own.size(), unset,
            (int) documents.countByEmployeeId(user.getId()));
    }

    @Transactional
    public ProfileOut getProfile(AuthUser me) { return profileOut(user(me)); }

    @Transactional
    public ProfileOut updateProfile(AuthUser me, PartialBody body) {
        User user = user(me);
        EmployeeProfile profile = profileOf(user);
        boolean visibleBefore = profile.isOpenToWork();
        // validate everything first, then apply: a bad field must not leave half an update behind
        String fullName = body.has("full_name") ? body.text("full_name", 1, 120) : null;
        String headline = body.text("headline", 0, 200), bio = body.text("bio", 0, 5000), location = body.text("location", 0, 120);
        Double years = body.number("years_experience", 0, 70);
        List<String> interests = body.textList("interests", 30, 80);
        Integer capacity = body.integer("weekly_capacity_hours", 0, 80);
        LocalDate availableFrom = body.date("available_from");
        Boolean open = body.bool("open_to_work");

        if (fullName != null) user.setFullName(fullName);                       // never null
        if (body.has("headline")) profile.setHeadline(headline);
        if (body.has("bio")) profile.setBio(bio);
        if (body.has("location")) profile.setLocation(location);
        if (body.has("years_experience")) profile.setYearsExperience(years);
        if (body.has("interests")) profile.setInterests(interests == null ? new ArrayList<>() : new ArrayList<>(new LinkedHashSet<>(interests)));
        if (capacity != null) profile.setWeeklyCapacityHours(capacity);          // never null
        if (body.has("available_from")) profile.setAvailableFrom(availableFrom);
        if (open != null) profile.setOpenToWork(open);
        profiles.saveAndFlush(profile);
        if (profile.isOpenToWork() != visibleBefore) audit.action("profile.visibility_changed").actor(user).detail("open_to_work", profile.isOpenToWork()).write();
        return profileOut(user);
    }

    // ----------------------------------------------------------------------------------------------- skills
    @Transactional(readOnly = true)
    public List<EmployeeSkillOut> listSkills(AuthUser me) {
        LocalDate today = LocalDate.now();
        EmployeeData d = data.loadOne(me.id(), today, today, false);
        if (d == null) return List.of();
        return d.skills().stream().map(s -> EmployeeDataService.skillOut(s, d.evidenceOf(s), null)).toList();
    }

    private String evidenceFor(Long userId, Long employeeSkillId) {
        LocalDate today = LocalDate.now();
        EmployeeData d = data.loadOne(userId, today, today, false);
        return d == null ? "DECLARED" : d.evidence().getOrDefault(employeeSkillId, "DECLARED");
    }

    @Transactional
    public EmployeeSkillOut addSkill(AuthUser me, EmployeeSkillIn in) {
        User user = user(me);
        if (in.skillId() == null && (in.label() == null || in.label().isBlank())) throw ApiException.unprocessable("Choose a skill from the catalogue or type a skill name");
        if (in.years() != null && (in.years() < 0 || in.years() > 70)) throw ApiException.unprocessable("years: must be between 0 and 70");
        if (in.notes() != null && in.notes().length() > 500) throw ApiException.unprocessable("notes: must be at most 500 characters");
        if (in.label() != null && in.label().length() > 255) throw ApiException.unprocessable("label: must be at most 255 characters");
        ParsedLevel parsed = LevelParser.interpret(in.level());
        SkillIndex index = indexHolder.get();
        Long skillId = in.skillId();
        String label = in.label() == null ? "" : TextNorm.clean(in.label()).trim();
        if (skillId != null) {
            SkillIndex.SkillInfo info = index.skills.get(skillId);
            if (info == null) throw ApiException.unprocessable("Unknown skill");
            label = info.label();
        } else {
            SkillIndex.SkillHit hit = index.resolve(label);
            if (hit != null && hit.score() >= 0.97) { skillId = hit.id(); label = hit.label(); }      // an exact catalogue name: link it
        }
        String key = TextNorm.compactKey(label);
        if (key.isEmpty()) throw ApiException.unprocessable("Skill name is empty");
        key = key.length() > 255 ? key.substring(0, 255) : key;
        String levelInput = in.level() == null ? null : cut(String.valueOf(in.level()), 80);
        EmployeeSkill existing = skills.findByEmployeeIdAndLabelKey(user.getId(), key).orElse(null);
        if (existing != null && !existing.isLevelAssumed()) throw ApiException.conflict("'" + label + "' is already on your profile - edit it instead");
        if (existing != null) {      // it was added automatically from a document: the employee now states their real level
            existing.setLevel(parsed.level());
            existing.setLevelInput(levelInput);
            existing.setLevelAssumed(parsed.assumed());
            existing.setYears(in.years() != null ? in.years() : (parsed.years() != null ? parsed.years() : existing.getYears()));
            if (in.notes() != null) existing.setNotes(in.notes());
            if (existing.getSkillId() == null) existing.setSkillId(skillId);
            existing.setFromDocument(false);
            skills.saveAndFlush(existing);
            return EmployeeDataService.skillOut(existing, evidenceFor(user.getId(), existing.getId()), parsed.how());
        }
        EmployeeSkill s = new EmployeeSkill();
        s.setEmployeeId(user.getId());
        s.setSkillId(skillId);
        s.setLabel(cut(label, 255));
        s.setLabelKey(key);
        s.setLevel(parsed.level());
        s.setLevelInput(levelInput);
        s.setYears(in.years() != null ? in.years() : parsed.years());
        s.setNotes(in.notes());
        s.setLevelAssumed(parsed.assumed());
        skills.saveAndFlush(s);
        return EmployeeDataService.skillOut(s, evidenceFor(user.getId(), s.getId()), parsed.how());
    }

    private EmployeeSkill ownSkill(AuthUser me, long skillId) {
        return skills.findById(skillId).filter(s -> s.getEmployeeId().equals(me.id())).orElseThrow(() -> ApiException.notFound("Skill not found"));
    }

    @Transactional
    public EmployeeSkillOut updateSkill(AuthUser me, long skillId, PartialBody body) {
        EmployeeSkill skill = ownSkill(me, skillId);
        Object level = body.scalar("level");
        Double years = body.number("years", 0, 70);
        String notes = body.text("notes", 0, 500);
        String interpretation = null;
        if (level != null) {
            ParsedLevel parsed = LevelParser.interpret(level);
            skill.setLevel(parsed.level());
            skill.setLevelInput(cut(String.valueOf(level), 80));
            skill.setLevelAssumed(parsed.assumed());
            interpretation = parsed.how();
            if (!body.has("years") && parsed.years() != null) skill.setYears(parsed.years());
        }
        if (body.has("years")) skill.setYears(years);
        if (body.has("notes")) skill.setNotes(notes);
        skills.saveAndFlush(skill);
        return EmployeeDataService.skillOut(skill, evidenceFor(me.id(), skill.getId()), interpretation);
    }

    @Transactional
    public MessageOut deleteSkill(AuthUser me, long skillId) {
        skills.delete(ownSkill(me, skillId));
        return new MessageOut("Skill removed");
    }

    // ----------------------------------------------------------------------------------------------- summary
    @Transactional
    public MySummaryOut summary(AuthUser me) {
        ProfileOut profile = profileOut(user(me));
        return new MySummaryOut(profile, allocations.countByEmployeeIdAndStatus(me.id(), AllocationStatus.PROPOSED),
            allocations.countByEmployeeIdAndStatus(me.id(), AllocationStatus.ACCEPTED));
    }

    private static String cut(String s, int max) { return s.length() <= max ? s : s.substring(0, max); }
}
