import { HttpErrorResponse } from '@angular/common/http';

import { Component, DestroyRef, OnInit, inject, signal } from '@angular/core';

import { FormBuilder, ReactiveFormsModule, Validators } from '@angular/forms';

import { takeUntilDestroyed } from '@angular/core/rxjs-interop';

import { finalize } from 'rxjs';

import { ApplicationSettings, PerplexityEffort } from './application-settings.model';

import { ApplicationSettingsService } from './application-settings.service';

@Component({
  selector: 'jhi-application-settings',
  standalone: true,
  imports: [ReactiveFormsModule],
  templateUrl: './application-settings.component.html',
})
export class ApplicationSettingsComponent implements OnInit {
  private readonly settingsService = inject(ApplicationSettingsService);

  private readonly formBuilder = inject(FormBuilder);

  private readonly destroyRef = inject(DestroyRef);

  // Состояние страницы
  readonly loading = signal(false);

  readonly saving = signal(false);

  readonly errorMessage = signal<string | null>(null);

  readonly successMessage = signal<string | null>(null);

  readonly conflict = signal(false);

  // Последняя сохранённая версия настроек
  readonly savedSettings = signal<ApplicationSettings | null>(null);

  // Доступные режимы анализа
  readonly effortOptions: PerplexityEffort[] = ['fast', 'low', 'medium', 'high'];

  // Форма редактирования настроек
  readonly settingsForm = this.formBuilder.nonNullable.group({
    perplexityPrompt: ['', [Validators.required, Validators.maxLength(10000), Validators.pattern(/\S/)]],

    perplexityLiveEnabled: [false],

    perplexityMaxNews: [2, [Validators.required, Validators.min(1), Validators.max(10), Validators.pattern(/^\d+$/)]],

    perplexitySearchDays: [30, [Validators.required, Validators.min(1), Validators.max(365), Validators.pattern(/^\d+$/)]],

    perplexityMaxTokens: [600, [Validators.required, Validators.min(100), Validators.max(8000), Validators.pattern(/^\d+$/)]],

    perplexityEffort: this.formBuilder.nonNullable.control<PerplexityEffort>('fast', Validators.required),

    version: [0],
  });

  // При открытии страницы загружаем настройки
  ngOnInit(): void {
    this.loadSettings();

    this.settingsForm.valueChanges.pipe(takeUntilDestroyed(this.destroyRef)).subscribe(() => {
      this.successMessage.set(null);
    });
  }

  // Получение настроек с backend
  loadSettings(): void {
    if (this.loading() || this.saving()) {
      return;
    }

    this.loading.set(true);

    this.errorMessage.set(null);

    this.successMessage.set(null);

    this.settingsService
      .getSettings()
      .pipe(
        takeUntilDestroyed(this.destroyRef),
        finalize(() => this.loading.set(false)),
      )
      .subscribe({
        next: settings => {
          this.savedSettings.set(settings);

          this.settingsForm.reset(settings);

          this.conflict.set(false);
        },

        error: (error: HttpErrorResponse) => {
          this.handleError(error);
        },
      });
  }

  // Сохранение настроек
  save(): void {
    if (this.saving() || this.loading() || this.conflict() || !this.savedSettings() || this.settingsForm.pristine) {
      return;
    }

    if (this.settingsForm.invalid) {
      this.settingsForm.markAllAsTouched();

      this.errorMessage.set('Проверьте правильность заполнения полей.');

      return;
    }

    const settings: ApplicationSettings = {
      ...this.settingsForm.getRawValue(),

      perplexityPrompt: this.settingsForm.controls.perplexityPrompt.value.trim(),
    };

    // Предупреждение при включении платных запросов
    if (settings.perplexityLiveEnabled && !this.savedSettings()?.perplexityLiveEnabled) {
      const confirmed = window.confirm(
        'Вы включаете реальные запросы к Perplexity. ' + 'При выполнении анализа будут расходоваться API-кредиты. ' + 'Продолжить?',
      );

      if (!confirmed) {
        return;
      }
    }

    this.saving.set(true);

    this.errorMessage.set(null);

    this.successMessage.set(null);

    this.settingsService
      .updateSettings(settings)
      .pipe(
        takeUntilDestroyed(this.destroyRef),
        finalize(() => this.saving.set(false)),
      )
      .subscribe({
        next: updatedSettings => {
          this.savedSettings.set(updatedSettings);

          this.settingsForm.reset(updatedSettings);

          this.successMessage.set('Настройки успешно сохранены.');
        },

        error: (error: HttpErrorResponse) => {
          this.handleError(error);
        },
      });
  }

  // Отмена несохранённых изменений
  cancel(): void {
    const settings = this.savedSettings();

    if (!settings || this.saving()) {
      return;
    }

    this.settingsForm.reset(settings);

    if (!this.conflict()) {
      this.errorMessage.set(null);
    }

    this.successMessage.set(null);
  }

  // Обработка ошибок
  private handleError(error: HttpErrorResponse): void {
    switch (error.status) {
      case 400:
        this.errorMessage.set('Настройки содержат недопустимые значения.');

        break;

      case 403:
        this.errorMessage.set('Недостаточно прав для управления настройками.');

        break;

      case 409:
        this.conflict.set(true);

        this.errorMessage.set('Настройки были изменены другим администратором. ' + 'Загрузите актуальную версию перед сохранением.');

        break;

      default:
        this.errorMessage.set('Не удалось выполнить операцию. Проверьте соединение с сервером.');
    }
  }
}
